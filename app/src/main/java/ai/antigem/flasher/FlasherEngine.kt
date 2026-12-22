package ai.antigem.flasher

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.OpenableColumns
import ai.antigem.data.local.LocalEnvironmentManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

object FlasherEngine {
    const val ACTION_USB_PERMISSION = "ai.antigem.flasher.USB_PERMISSION"
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cancelFlag = AtomicBoolean(false)
    private var activeJob: Job? = null

    private val PROTECTED_PACKAGES = setOf(
        "android", "com.android.systemui", "com.android.settings", "com.android.phone",
        "com.android.providers.settings", "com.android.shell", "com.miui.home"
    )

    val presetBloatList = listOf(
        BloatPackage("com.miui.analytics", "MIUI Analytics", "Xiaomi", "Telemetry"),
        BloatPackage("com.miui.msa.global", "MSA (System Ads)", "Xiaomi", "Ads"),
        BloatPackage("com.xiaomi.mipicks", "GetApps", "Xiaomi", "Store"),
        BloatPackage("com.miui.daemon", "MIUI Daemon", "Xiaomi", "Telemetry"),
        BloatPackage("com.xiaomi.joyose", "Joyose", "Xiaomi", "Tracker"),
        BloatPackage("com.facebook.services", "Meta Services", "Global", "Bloat"),
        BloatPackage("com.facebook.system", "Meta App Installer", "Global", "Bloat"),
        BloatPackage("com.google.android.apps.tachyon", "Google Meet / Duo", "Google", "App"),
        BloatPackage("com.google.android.videos", "Google TV", "Google", "App"),
        BloatPackage("com.heytap.market", "App Market", "Oplus", "Store"),
        BloatPackage("com.samsung.android.bixby.agent", "Bixby Voice", "Samsung", "Assistant")
    )

    data class UiState(
        val device: UsbDeviceSnapshot = UsbDeviceSnapshot(),
        val aospStage: AospStage = AospStage.IDLE,
        val aospStatusText: String = "Pick an AOSP ROM ZIP to auto-prepare.",
        val aospProgress: Float = 0f,
        val romReport: RomReport = RomReport(),
        val recoveryFileName: String = "",
        val recoveryLocalPath: String = "",
        val isRunning: Boolean = false,
        val runningTitle: String = "",
        val liveLog: List<String> = listOf("[${now()}] Flasher ready. Connect phone via USB-OTG or instruct AI above."),
        val lastResult: CommandRunResult? = null,
        val toolInstalledMap: Map<String, Boolean> = emptyMap(),
        val toolBusyId: String? = null,
        val aiMonitorText: String = "AI Ready — tell me exact steps (e.g. 'only flash recovery, do not reboot').",
        val plannedAction: AiPlannedAction? = null,
        val bloatList: List<BloatPackage> = presetBloatList,
        val githubPreview: GitHubRepoPreview? = null,
        val importedTools: List<GitHubRepoPreview> = emptyList()
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    val coreTools = listOf(
        ToolPack("gh", "GitHub CLI (gh)", false, "Sign in to GitHub, clone, fetch releases & view pass/fail.", "apt-get update && pkg install -y gh", "command -v gh", "pkg uninstall -y gh", "GITHUB"),
        ToolPack("adb_fastboot", "ADB & Fastboot CLI", false, "Optional Termux CLI fallback (Native USB-OTG is built in!).", "pkg install -y android-tools libusb", "command -v adb && command -v fastboot", "pkg uninstall -y android-tools", "OPTIONAL"),
        ToolPack("archive", "Archive Pack (7z / unrar / tar)", false, "Extract .7z, .rar, .tgz, .zip ROM archives.", "pkg install -y p7zip unrar unzip tar pv sed", "command -v 7z && command -v tar", "pkg uninstall -y p7zip unrar"),
        ToolPack("python", "Python 3 + pip", false, "Required for MiTool & payload-dumper.", "pkg install -y python python-pip", "command -v python3", "pkg uninstall -y python"),
        ToolPack("payload", "Payload Dumper", false, "Extract boot.img, init_boot.img, vendor_boot.img from payload.bin.", "pkg install -y python && pip install -U payload-dumper", "python3 -c 'import payload_dumper'", "pip uninstall -y payload-dumper")
    )

    val brandPacks = listOf(
        ToolPack("xiaomi", "Xiaomi / Redmi / POCO (MiTool)", true, "MiTool (miapply/miunlock) + Stock fastboot .tgz rules.", "pkg install -y python libusb && pip install -U pymitool", "command -v mitool || python3 -c 'import mitool'", "pip uninstall -y pymitool", "MITOOL"),
        ToolPack("pixel", "Google Pixel Pack", true, "Official factory image & OTA sideload rules.", "echo 'Pixel pack enabled'", "true", "echo 'Disabled'"),
        ToolPack("oplus", "OnePlus / OPPO / Realme", true, "Fastbootd, super sparse chunking & payload workflow.", "pkg install -y python && pip install -U payload-dumper", "python3 -c 'import payload_dumper'", "pip uninstall -y payload-dumper"),
        ToolPack("motorola", "Motorola Pack", true, "flashfile.xml parsing & fastboot unlock helper.", "echo 'Motorola pack enabled'", "true", "echo 'Disabled'"),
        ToolPack("nothing", "Nothing Pack", true, "Nothing OS fastboot & payload workflow.", "echo 'Nothing pack enabled'", "true", "echo 'Disabled'"),
        ToolPack("samsung", "Samsung (Odin / Download Mode)", true, "Firmware lookup & ADB Debloat only.", "echo 'Samsung uses Download Mode (Odin), not fastboot.'", "true", "echo 'Disabled'", "LIMITED", "Samsung does not use fastboot; use PC Odin or Linux Heimdall for flashing.")
    )

    private fun now(): String = timeFmt.format(Date())

    fun log(msg: String) {
        _state.update { s -> s.copy(liveLog = (s.liveLog + "[${now()}] $msg").takeLast(400)) }
    }

    fun clearLog() {
        _state.update { it.copy(liveLog = listOf("[${now()}] Log cleared."), lastResult = null) }
    }

    fun cancelActiveJob(context: Context) {
        cancelFlag.set(true)
        activeJob?.cancel()
        FlasherForegroundService.stop(context)
        log("⚠ Job stopped by user.")
        _state.update {
            it.copy(
                isRunning = false,
                toolBusyId = null,
                aospStage = if (it.aospStage.step in 2..5) AospStage.FAILED else it.aospStage,
                aospStatusText = "Cancelled by user.",
                aiMonitorText = "Stopped cleanly."
            )
        }
    }

    /**
     * Parses exact user instruction (English or Gujarati) into customized commands.
     * Example: "only flash recovery.img, no reboot" -> ONLY fastboot flash recovery!
     */
    fun planFromInstruction(instruction: String) {
        val raw = instruction.trim()
        if (raw.isEmpty()) return
        val low = raw.lowercase()
        val report = _state.value.romReport
        val recPath = _state.value.recoveryLocalPath
        val romPath = report.localPath
        val fileName = report.fileName.ifBlank { File(recPath).name }.ifBlank { "<selected_file>" }

        val noReboot = low.contains("no reboot") || low.contains("dont reboot") || low.contains("don't reboot") ||
            low.contains("reboot na") || low.contains("reboot nai") || low.contains("na krta") || low.contains("na kar")
        val wantSlotB = low.contains("slot b") || low.contains("_b")
        val wantSlotA = low.contains("slot a") || low.contains("_a")
        val slotSuffix = when { wantSlotB -> "_b"; wantSlotA -> "_a"; else -> "" }

        val wantLock = low.contains("clean & lock") || low.contains("clean and lock") ||
            (low.contains("lock") && !low.contains("unlock"))
        val wantSaveData = low.contains("save data") || low.contains("dirty") || low.contains("data save")
        val wantUnlock = low.contains("unlock")
        val wantDebloat = low.contains("debloat") || low.contains("bloat")
        val wantAospAuto = low.contains("aosp") && (low.contains("auto") || low.contains("sideload"))

        val partition = listOf("init_boot", "vendor_boot", "recovery", "boot", "dtbo", "vbmeta", "super")
            .firstOrNull { low.contains(it) }

        val cmds = mutableListOf<String>()
        var risk = RiskLevel.MEDIUM
        val summary: String

        when {
            wantUnlock -> {
                risk = RiskLevel.CRITICAL
                cmds += "fastboot getvar unlocked"
                cmds += if (low.contains("xiaomi") || low.contains("mi")) "miunlock" else "fastboot flashing unlock"
                summary = "Bootloader unlock plan (data wipe warning applies)."
            }
            wantDebloat -> {
                risk = RiskLevel.LOW
                cmds += "adb shell pm list packages -3"
                summary = "Scan installed packages for safe debloating."
            }
            wantAospAuto && romPath.isNotBlank() -> {
                summary = "Full AOSP Auto Flasher pipeline (prepare -> recovery -> watch sideload -> auto sideload)."
                cmds += if (recPath.isNotBlank()) "fastboot flash recovery$slotSuffix '$recPath'" else "# No separate recovery.img staged"
                if (!noReboot) cmds += "fastboot reboot recovery"
                cmds += "# Auto-watch for 'sideload' -> adb sideload '$romPath'"
            }
            partition != null -> {
                val imgPath = if (partition == "recovery" && recPath.isNotBlank()) recPath else romPath
                cmds += "fastboot getvar product"
                cmds += "fastboot flash $partition$slotSuffix '$imgPath'"
                if (!noReboot && (low.contains("reboot bootloader"))) cmds += "fastboot reboot-bootloader"
                else if (!noReboot && low.contains("reboot recovery")) cmds += "fastboot reboot recovery"
                else if (!noReboot && low.contains("reboot")) cmds += "fastboot reboot"
                risk = if (partition == "super") RiskLevel.CRITICAL else RiskLevel.MEDIUM
                summary = "Exact instruction: flash $partition$slotSuffix ONLY${if (noReboot) " (NO REBOOT as requested)" else ""}."
            }
            low.contains("stock") || low.contains("miui") || low.contains("hyperos") -> {
                val script = when {
                    wantLock -> { risk = RiskLevel.CRITICAL; "flash_all_lock.sh" }
                    wantSaveData -> { risk = RiskLevel.LOW; "flash_all_except_data_storage.sh" }
                    else -> "flash_all.sh"
                }
                cmds += "fastboot getvar product"
                cmds += "bash $script"
                if (noReboot) cmds += "# Reboot skipped per your instruction"
                summary = "Mi Stock ROM ($script)${if (wantLock) " — LOCKS BOOTLOADER!" else " — stays UNLOCKED"}."
            }
            low.contains("sideload") && romPath.isNotBlank() -> {
                cmds += "adb sideload '$romPath'"
                summary = "Direct ADB sideload of $fileName${if (noReboot) " (no auto reboot)" else ""}."
            }
            else -> {
                cmds += "fastboot getvar product"
                if (romPath.isNotBlank()) cmds += "# File staged: $fileName — specify partition or mode (e.g. 'only flash recovery, no reboot')"
                summary = "Parsed '$raw'. Confirm or refine target partition/mode."
            }
        }

        val plan = AiPlannedAction(raw, summary, cmds, risk, noReboot)
        _state.update { it.copy(plannedAction = plan, aiMonitorText = "AI Plan Ready: $summary") }
        log("🤖 AI Plan: $summary")
    }

    fun executePlannedAction(context: Context) {
        val plan = _state.value.plannedAction ?: return
        _state.update { it.copy(plannedAction = null) }
        if (plan.commands.any { it.contains("Auto-watch for 'sideload'") }) {
            startAospAutoFlash(context, _state.value.recoveryLocalPath.isNotBlank())
            return
        }
        runBatchSmartCommands(context, "AI Custom Plan", plan.commands.filterNot { it.trim().startsWith("#") })
    }

    fun dismissPlannedAction() = _state.update { it.copy(plannedAction = null) }

    /** Executes multiple commands sequentially using Native USB-OTG first, falling back to Termux shell cleanly. */
    fun runBatchSmartCommands(context: Context, title: String, commands: List<String>) {
        if (commands.isEmpty()) return
        if (_state.value.isRunning) { log("⚠ Another job is already running."); return }
        cancelFlag.set(false)
        FlasherForegroundService.start(context, title, "Running ${commands.size} step(s)...")
        activeJob = scope.launch {
            val started = System.currentTimeMillis()
            _state.update { it.copy(isRunning = true, runningTitle = title, aiMonitorText = "Executing $title...") }
            var lastExit = 0
            val outBuf = StringBuilder()
            try {
                for ((idx, cmd) in commands.withIndex()) {
                    if (cancelFlag.get()) throw IllegalStateException("Cancelled by user")
                    FlasherForegroundService.update(context, title, cmd, ((idx * 100) / commands.size))
                    val (exit, out) = executeSingleSmart(context, cmd)
                    outBuf.appendLine(out)
                    lastExit = exit
                    if (exit != 0) throw IllegalStateException("Step failed ($cmd) exit=$exit")
                }
                val dur = System.currentTimeMillis() - started
                val res = CommandRunResult(title, commands.joinToString(" && "), 0, dur, outBuf.toString().takeLast(4000), true)
                log("✅ SUCCESS: $title (${dur / 1000.0}s)")
                _state.update { it.copy(isRunning = false, runningTitle = "", lastResult = res, aiMonitorText = "✅ '$title' finished cleanly.") }
            } catch (e: Exception) {
                val dur = System.currentTimeMillis() - started
                val err = e.message ?: "Failed"
                val code = if (lastExit != 0) lastExit else 1
                val res = CommandRunResult(title, commands.joinToString(" && "), code, dur, "$err\n$outBuf".takeLast(4000), false)
                log("❌ FAILED: $err")
                _state.update { it.copy(isRunning = false, runningTitle = "", lastResult = res, aiMonitorText = "❌ $err") }
            } finally {
                FlasherForegroundService.stop(context)
            }
        }
    }

    fun runTrackedCommand(context: Context, title: String, command: String, timeoutSeconds: Long = 300, onDone: ((CommandRunResult) -> Unit)? = null) {
        if (_state.value.isRunning) { log("⚠ Another job is already running."); return }
        cancelFlag.set(false)
        FlasherForegroundService.start(context, title, command)
        activeJob = scope.launch {
            _state.update { it.copy(isRunning = true, runningTitle = title, aiMonitorText = "Running $title...") }
            val started = System.currentTimeMillis()
            val (exit, out) = executeSingleSmart(context, command, timeoutSeconds)
            val dur = System.currentTimeMillis() - started
            val res = CommandRunResult(title, command, exit, dur, out.takeLast(4000), exit == 0)
            log(if (res.succeeded) "✅ SUCCESS: $title (exit 0)" else "❌ FAILED: $title (exit $exit)")
            _state.update {
                it.copy(
                    isRunning = false, runningTitle = "", lastResult = res,
                    aiMonitorText = if (res.succeeded) "✅ '$title' succeeded (exit 0)." else "❌ '$title' failed (exit $exit)."
                )
            }
            FlasherForegroundService.stop(context)
            onDone?.invoke(res)
        }
    }

    private suspend fun executeSingleSmart(context: Context, command: String, timeoutSeconds: Long = 300): Pair<Int, String> {
        val cmd = command.trim()
        log("$ $cmd")
        val um = context.getSystemService(Context.USB_SERVICE) as UsbManager

        // 1. Try Native USB-OTG Fastboot first (NO Termux:API needed!)
        if (cmd.startsWith("fastboot ")) {
            val fbDev = FlasherUsbProtocol.findFastbootDevice(um)
            if (fbDev != null && um.hasPermission(fbDev)) {
                val client = FlasherUsbProtocol.FastbootClient.open(um, fbDev)
                if (client != null) {
                    client.use { fb ->
                        val args = splitShellArgs(cmd.removePrefix("fastboot ").trim())
                        if (args.size >= 3 && args[0] == "flash") {
                            val part = args[1]
                            val file = File(args[2])
                            val r = fb.flashImageFile(part, file, { log(it) }, { pct ->
                                FlasherForegroundService.update(context, "Flashing $part", "${(pct * 100).toInt()}%", (pct * 100).toInt())
                            })
                            log(if (r.ok) "OKAY ${r.payload}" else "FAIL ${r.payload}")
                            return (if (r.ok) 0 else 1) to r.payload
                        } else if (args.size >= 2 && args[0] == "getvar") {
                            val r = fb.command("getvar:${args[1]}")
                            r.info.forEach { log("(bootloader) $it") }
                            log(if (r.ok) "${args[1]}: ${r.payload}" else "FAIL ${r.payload}")
                            return (if (r.ok) 0 else 1) to (r.info.joinToString("\n") + "\n" + r.payload)
                        } else {
                            val fbCmd = when (args.firstOrNull()) {
                                "reboot-bootloader" -> "reboot-bootloader"
                                "reboot" -> if (args.getOrNull(1) == "recovery") "reboot-recovery" else if (args.getOrNull(1) == "fastboot") "reboot-fastboot" else "reboot"
                                "erase" -> "erase:${args.getOrNull(1).orEmpty()}"
                                "set_active" -> "set_active:${args.getOrNull(1).orEmpty()}"
                                "flashing" -> "flashing ${args.drop(1).joinToString(" ")}"
                                "oem" -> "oem ${args.drop(1).joinToString(" ")}"
                                else -> args.joinToString(":")
                            }
                            val r = fb.command(fbCmd, 45_000)
                            r.info.forEach { log("(bootloader) $it") }
                            log(if (r.ok) "OKAY ${r.payload}" else "FAIL ${r.payload}")
                            return (if (r.ok) 0 else 1) to r.payload
                        }
                    }
                }
            }
        }

        // 2. Try Native USB-OTG ADB (sideload / shell)
        if (cmd.startsWith("adb ")) {
            val adbDev = FlasherUsbProtocol.findAdbDevice(um)
            if (adbDev != null && um.hasPermission(adbDev)) {
                val keyDir = File(context.filesDir, "adb_keys")
                val adb = FlasherUsbProtocol.AdbClient.open(um, adbDev, keyDir)
                if (adb != null) {
                    adb.use { client ->
                        val rest = cmd.removePrefix("adb ").trim()
                        if (rest.startsWith("sideload ")) {
                            val path = splitShellArgs(rest.removePrefix("sideload ").trim()).firstOrNull().orEmpty()
                            val (ok, msg) = client.sideloadFile(File(path), { log(it) }, { pct ->
                                FlasherForegroundService.update(context, "USB Sideload", "${(pct * 100).toInt()}%", (pct * 100).toInt())
                            })
                            log(msg)
                            return (if (ok) 0 else 1) to msg
                        } else if (rest.startsWith("shell ")) {
                            val (ok, out) = client.runShell(rest.removePrefix("shell ").trim())
                            out.lines().filter { it.isNotBlank() }.forEach { log(it) }
                            return (if (ok) 0 else 1) to out
                        }
                    }
                }
            }
        }

        // 3. Fallback to AntiGem's built-in Linux terminal environment
        val res = LocalEnvironmentManager.executeCommand(cmd, context, timeoutSeconds = timeoutSeconds) {
            if (it.isNotBlank()) log(it)
        }
        return res.exitCode to res.output
    }

    // ---- Debloater ----
    fun scanInstalledPackages(context: Context) {
        scope.launch {
            log("Scanning third-party & bloat packages...")
            val (_, out) = executeSingleSmart(context, "adb shell pm list packages")
            val installed = out.lines().mapNotNull {
                it.trim().takeIf { l -> l.startsWith("package:") }?.removePrefix("package:")?.trim()
            }.toSet()
            if (installed.isEmpty()) {
                log("No ADB package list returned. Showing safe curated presets (connect USB ADB to run).")
                return@launch
            }
            val merged = presetBloatList.map { it.copy(removed = it.packageName !in installed) } +
                installed.filter { p -> presetBloatList.none { it.packageName == p } && p !in PROTECTED_PACKAGES }
                    .take(40).map { p -> BloatPackage(p, p.substringAfterLast('.'), "Device", "Installed", safeToRemove = true) }
            _state.update { it.copy(bloatList = merged) }
            log("✅ Found ${installed.size} packages.")
        }
    }

    fun debloatOrRestore(context: Context, pkg: BloatPackage, remove: Boolean) {
        if (remove && pkg.packageName in PROTECTED_PACKAGES) {
            log("❌ BLOCKED: ${pkg.packageName} is critical to Android boot!")
            return
        }
        val cmd = if (remove) "adb shell pm uninstall -k --user 0 ${pkg.packageName}"
        else "adb shell cmd package install-existing ${pkg.packageName}"
        runTrackedCommand(context, if (remove) "Debloat ${pkg.label}" else "Restore ${pkg.label}", cmd, 30) { res ->
            if (res.succeeded) {
                _state.update { s ->
                    s.copy(bloatList = s.bloatList.map { if (it.packageName == pkg.packageName) it.copy(removed = remove) else it })
                }
            }
        }
    }

    // ---- GitHub Link Importer (Inspect -> Approve -> Install + Add Skill) ----
    fun inspectGitHubLink(url: String) {
        val clean = url.trim().removeSuffix(".git").removeSuffix("/")
        val match = Regex("""github\.com/([^/]+)/([^/]+)""").find(clean)
        if (match == null) {
            log("❌ Invalid GitHub URL: $url")
            return
        }
        val owner = match.groupValues[1]
        val repo = match.groupValues[2]
        val fullName = "$owner/$repo"
        scope.launch {
            log("Inspecting GitHub repo $fullName...")
            val meta = runCatching { JSONObject(httpGet("https://api.github.com/repos/$fullName")) }.getOrNull()
            val branch = meta?.optString("default_branch")?.takeIf { it.isNotBlank() } ?: "main"
            val desc = meta?.optString("description").orEmpty().ifBlank { "GitHub tool repository" }
            val readme = runCatching { httpGet("https://raw.githubusercontent.com/$fullName/$branch/README.md") }.getOrDefault("")
            val skillMd = runCatching { httpGet("https://raw.githubusercontent.com/$fullName/$branch/SKILL.md") }.getOrDefault("")
            val installSh = runCatching { httpGet("https://raw.githubusercontent.com/$fullName/$branch/install.sh") }.getOrDefault("")
            val pyproject = runCatching { httpGet("https://raw.githubusercontent.com/$fullName/$branch/pyproject.toml") }.getOrDefault("")

            val warnings = mutableListOf<String>()
            if (installSh.contains("/data/data/com.termux")) warnings += "Script references com.termux path (will adapt \$PREFIX)."
            if (installSh.contains("curl") && installSh.contains("bash")) warnings += "Installer pipes curl to bash — review carefully!"

            val installCmd = when {
                pyproject.contains("name = \"") -> {
                    val pkgName = Regex("""name\s*=\s*"([^"]+)"""").find(pyproject)?.groupValues?.get(1) ?: repo
                    "pip install -U $pkgName || pip install -U git+https://github.com/$fullName.git"
                }
                installSh.isNotBlank() -> "git clone --depth 1 https://github.com/$fullName.git \"\$HOME/tools/$repo\""
                else -> "git clone --depth 1 https://github.com/$fullName.git \"\$HOME/tools/$repo\""
            }
            val previewText = (skillMd.ifBlank { installSh }.ifBlank { readme }).take(700)
            _state.update {
                it.copy(
                    githubPreview = GitHubRepoPreview(
                        repoUrl = "https://github.com/$fullName",
                        fullName = fullName,
                        description = desc,
                        hasSkillMd = skillMd.isNotBlank(),
                        skillContent = skillMd,
                        installCommand = installCmd,
                        scriptPreview = previewText,
                        warnings = warnings
                    )
                )
            }
            log("✅ Inspected $fullName${if (skillMd.isNotBlank()) " (SKILL.md found!)" else ""}")
        }
    }

    fun installInspectedGitHubTool(context: Context) {
        val preview = _state.value.githubPreview ?: return
        runTrackedCommand(context, "Install ${preview.fullName}", preview.installCommand, 600) { res ->
            if (res.succeeded) {
                if (preview.hasSkillMd && preview.skillContent.isNotBlank()) {
                    val skillName = preview.fullName.substringAfter('/').lowercase().replace(Regex("[^a-z0-9_-]"), "-")
                    val dir = File(LocalEnvironmentManager.getHomeDir(context), ".gemini/antigravity/skills/$skillName").apply { mkdirs() }
                    File(dir, "SKILL.md").writeText(preview.skillContent)
                    log("✅ Saved AI Skill to ~/.gemini/antigravity/skills/$skillName/SKILL.md")
                }
                _state.update { s ->
                    s.copy(
                        githubPreview = null,
                        importedTools = (s.importedTools.filterNot { it.fullName == preview.fullName } + preview)
                    )
                }
            }
        }
    }

    fun refreshInstalledTools(context: Context) {
        scope.launch {
            val status = mutableMapOf<String, Boolean>()
            (coreTools + brandPacks).forEach { pack ->
                val r = LocalEnvironmentManager.executeCommand(pack.verifyCmd, context, timeoutSeconds = 15)
                status[pack.id] = r.exitCode == 0
            }
            _state.update { it.copy(toolInstalledMap = status) }
        }
    }

    fun installOrRemoveTool(context: Context, pack: ToolPack, install: Boolean) {
        val cmd = if (install) pack.installCmd else pack.uninstallCmd
        _state.update { it.copy(toolBusyId = pack.id) }
        runTrackedCommand(context, if (install) "Install ${pack.name}" else "Remove ${pack.name}", cmd, 600) {
            _state.update { it.copy(toolBusyId = null) }
            refreshInstalledTools(context)
        }
    }

    fun copyUriToWorkspace(context: Context, uri: Uri, subFolder: String): Pair<String, File> {
        val (name, _) = queryMeta(context, uri)
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: File(context.filesDir, "flasher")
        val dir = File(base, "Flasher/$subFolder").apply { mkdirs() }
        val safeName = name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val dest = File(dir, safeName)
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dest).use { out -> input.copyTo(out, 64 * 1024) }
        }
        return name to dest
    }

    fun pickAndPrepareRom(context: Context, uri: Uri, autoCopyForCli: Boolean) {
        scope.launch {
            _state.update { it.copy(aospStage = AospStage.PREPARING, aospStatusText = "Inspecting archive...", aospProgress = 0.1f) }
            val report = withContext(Dispatchers.IO) { analyzeUri(context, uri) }
            var finalLocalPath = ""
            if (autoCopyForCli && report.sizeBytes in 1..(6L * 1024 * 1024 * 1024)) {
                val (_, copied) = withContext(Dispatchers.IO) { copyUriToWorkspace(context, uri, "roms") }
                finalLocalPath = copied.absolutePath
            }
            var autoRecPath = _state.value.recoveryLocalPath
            var autoRecName = _state.value.recoveryFileName
            if (report.hasRecoveryImg && report.recoveryEntryName.isNotBlank()) {
                val (ok, path) = withContext(Dispatchers.IO) { extractEntry(context, uri, report.fileName, report.recoveryEntryName) }
                if (ok) { autoRecPath = path; autoRecName = File(path).name; log("✅ Auto-extracted recovery: $autoRecName") }
            }
            val updated = report.copy(localPath = finalLocalPath)
            _state.update {
                it.copy(
                    romReport = updated,
                    recoveryLocalPath = autoRecPath,
                    recoveryFileName = autoRecName,
                    aospStage = if (updated.verdict == CheckVerdict.UNSAFE) AospStage.FAILED else AospStage.READY,
                    aospStatusText = if (updated.verdict == CheckVerdict.UNSAFE) "Unsafe/unreadable file" else "Prepared & ready!",
                    aospProgress = 0.2f,
                    aiMonitorText = updated.summary
                )
            }
            log("Pre-flight complete: ${updated.fileName} → ${updated.verdict.name}")
        }
    }

    fun pickRecoveryImage(context: Context, uri: Uri) {
        scope.launch {
            val (name, file) = withContext(Dispatchers.IO) { copyUriToWorkspace(context, uri, "recovery") }
            _state.update { it.copy(recoveryFileName = name, recoveryLocalPath = file.absolutePath) }
            log("✅ Recovery staged: $name")
        }
    }

    fun startAospAutoFlash(context: Context, flashRecovery: Boolean) {
        val st = _state.value
        val romPath = st.romReport.localPath
        if (romPath.isBlank() || !File(romPath).exists()) { log("❌ Pick an AOSP ROM ZIP first."); return }
        if (st.isRunning) { log("⚠ Another job is already running."); return }
        cancelFlag.set(false)
        FlasherForegroundService.start(context, "AOSP Auto Flasher", "Preparing...")
        activeJob = scope.launch {
            _state.update { it.copy(isRunning = true, runningTitle = "AOSP Auto Flasher", lastResult = null) }
            try {
                if (flashRecovery && st.recoveryLocalPath.isNotBlank() && File(st.recoveryLocalPath).exists()) {
                    _state.update { it.copy(aospStage = AospStage.FLASHING_RECOVERY, aospStatusText = "Flashing ${st.recoveryFileName}...", aospProgress = 0.3f) }
                    val (exit, _) = executeSingleSmart(context, "fastboot flash recovery '${st.recoveryLocalPath}'")
                    if (exit != 0) throw IllegalStateException("Recovery flash failed (exit $exit). Connect phone in Fastboot mode.")
                    _state.update { it.copy(aospStage = AospStage.REBOOTING_RECOVERY, aospStatusText = "Rebooting to recovery...", aospProgress = 0.45f) }
                    executeSingleSmart(context, "fastboot reboot recovery")
                }

                _state.update {
                    it.copy(
                        aospStage = AospStage.WAITING_SIDELOAD,
                        aospStatusText = "Tap 'Apply Update → Apply from ADB' on your phone — Sideload will start automatically!",
                        aospProgress = 0.6f,
                        aiMonitorText = "Watching USB-OTG & ADB for sideload mode..."
                    )
                }
                FlasherForegroundService.update(context, "AOSP Auto Flasher", "Waiting for Sideload mode...", 60)
                log("👀 Waiting for 'sideload' mode on phone...")

                var detected = false
                val um = context.getSystemService(Context.USB_SERVICE) as UsbManager
                val keyDir = File(context.filesDir, "adb_keys")
                var attempts = 0
                while (isActive && !cancelFlag.get() && attempts < 240) {
                    attempts++
                    val usbAdb = FlasherUsbProtocol.findAdbDevice(um)
                    if (usbAdb != null && um.hasPermission(usbAdb)) {
                        val c = FlasherUsbProtocol.AdbClient.open(um, usbAdb, keyDir)
                        val lbl = c?.use { it.deviceModeLabel() }
                        if (lbl == "sideload") { detected = true; break }
                    }
                    val cliOut = LocalEnvironmentManager.executeCommand("adb devices", context, timeoutSeconds = 8).output
                    if (cliOut.contains("sideload")) { detected = true; break }
                    delay(1200)
                }
                if (!detected) throw IllegalStateException("Timed out waiting for Sideload mode.")

                _state.update { it.copy(aospStage = AospStage.SIDELOADING, aospStatusText = "Auto-sideloading ${st.romReport.fileName}...", aospProgress = 0.75f) }
                val (slExit, slOut) = executeSingleSmart(context, "adb sideload '$romPath'", 1800)
                val ok = slExit == 0 || slOut.contains("DONE", true) || slOut.contains("Total xfer", true)
                if (!ok) throw IllegalStateException("Sideload failed (exit $slExit).")

                val res = CommandRunResult("AOSP Auto Sideload", "adb sideload '$romPath'", 0, 0L, slOut, true)
                log("✅ SUCCESS: AOSP ROM sideloaded!")
                _state.update { it.copy(isRunning = false, runningTitle = "", aospStage = AospStage.DONE, aospStatusText = "✅ Flashed! Reboot system or flash GApps.", aospProgress = 1f, lastResult = res, aiMonitorText = "✅ Sideload complete!") }
            } catch (e: Exception) {
                val msg = e.message ?: "Failed"
                log("❌ FAILED: $msg")
                _state.update { it.copy(isRunning = false, runningTitle = "", aospStage = AospStage.FAILED, aospStatusText = msg, lastResult = CommandRunResult("AOSP Auto", "aosp-auto", 1, 0L, msg, false), aiMonitorText = "❌ $msg") }
            } finally {
                FlasherForegroundService.stop(context)
            }
        }
    }

    fun scanUsbAndAdb(context: Context) {
        scope.launch {
            val um = context.getSystemService(Context.USB_SERVICE) as UsbManager
            val dev = FlasherUsbProtocol.findFastbootDevice(um) ?: FlasherUsbProtocol.findAdbDevice(um) ?: um.deviceList.values.firstOrNull()
            var mode = "NONE"; var codename = ""; var slot = ""; var unlocked: Boolean? = null; var name = ""; var nativeReady = false
            if (dev != null) {
                name = dev.productName ?: "USB Device (0x${dev.vendorId.toString(16)})"
                if (!um.hasPermission(dev)) {
                    val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                    um.requestPermission(dev, PendingIntent.getBroadcast(context, 0, Intent(ACTION_USB_PERMISSION), flags))
                } else {
                    nativeReady = true
                    FlasherUsbProtocol.FastbootClient.open(um, dev)?.use { fb ->
                        mode = "FASTBOOT"
                        codename = fb.getVar("product").orEmpty()
                        slot = fb.getVar("current-slot").orEmpty()
                        unlocked = when (fb.getVar("unlocked")?.lowercase()) { "yes", "true", "1" -> true; "no", "false", "0" -> false; else -> null }
                    } ?: FlasherUsbProtocol.AdbClient.open(um, dev, File(context.filesDir, "adb_keys"))?.use { adb ->
                        mode = adb.deviceModeLabel().uppercase()
                    }
                }
            }
            _state.update {
                it.copy(device = UsbDeviceSnapshot(dev != null, name, mode, codename, slot, unlocked, null, if (mode in setOf("DEVICE", "RECOVERY", "SIDELOAD")) mode.lowercase() else "", nativeReady))
            }
            log("USB Scan: mode=$mode codename=${codename.ifBlank { "—" }} nativeUsb=$nativeReady")
        }
    }

    fun approveFix() {
        _state.update { it.copy(romReport = it.romReport.copy(fixApproved = true)) }
        log("✅ Auto-fix approved.")
    }

    fun analyzeUri(context: Context, uri: Uri): RomReport {
        val (fileName, fileSize) = queryMeta(context, uri)
        val lower = fileName.lowercase()
        return when {
            lower.endsWith(".sh") || lower.endsWith(".bat") || lower.endsWith(".cmd") -> {
                val txt = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(StandardCharsets.UTF_8) } ?: ""
                val (fixed, issues, diffs, verdict) = analyzeAndFixScript(fileName, txt)
                RomReport(fileName, uri.toString(), "", fileSize, "Script", verdict, false, false, "", emptyList(), listOf(fileName), emptyList(), fileName, fixed, issues, diffs, "Script checked: ${verdict.name}")
            }
            lower.endsWith(".zip") -> inspectZip(context, uri, fileName, fileSize)
            lower.endsWith(".tgz") || lower.endsWith(".tar.gz") -> inspectTar(context, uri, fileName, fileSize, true)
            lower.endsWith(".tar") -> inspectTar(context, uri, fileName, fileSize, false)
            lower.endsWith(".img") -> RomReport(fileName, uri.toString(), "", fileSize, "Image", CheckVerdict.FLASHABLE, false, lower.contains("recovery"), "", listOf(fileName), emptyList(), emptyList(), "", "", emptyList(), emptyList(), "Image ready for flashing.")
            else -> RomReport(fileName, uri.toString(), "", fileSize, lower.substringAfterLast('.', "FILE").uppercase(), CheckVerdict.FIXABLE, summary = "Install Archive Pack for .7z/.rar.")
        }
    }

    private fun inspectZip(context: Context, uri: Uri, fileName: String, fileSize: Long): RomReport {
        val entries = mutableListOf<ArchiveEntry>(); val images = mutableListOf<String>(); val scripts = mutableListOf<String>()
        var hasPayload = false; var recEntry = ""; var scriptName = ""; var scriptTxt = ""
        context.contentResolver.openInputStream(uri)?.use { raw ->
            ZipInputStream(BufferedInputStream(raw)).use { zis ->
                var e = zis.nextEntry; var count = 0
                while (e != null && count < 500) {
                    count++
                    val n = e.name; val b = n.substringAfterLast('/').lowercase()
                    entries += ArchiveEntry(n, e.size.coerceAtLeast(0L), e.isDirectory)
                    if (!e.isDirectory) {
                        if (b == "payload.bin") hasPayload = true
                        if (b == "recovery.img" && recEntry.isBlank()) recEntry = n
                        if (b.endsWith(".img")) images += n
                        if (b.endsWith(".sh") || b.endsWith(".bat")) {
                            scripts += n
                            if (scriptTxt.isBlank()) {
                                val out = ByteArrayOutputStream(); val buf = ByteArray(4096); var tot = 0
                                while (tot < 128 * 1024) { val r = zis.read(buf, 0, minOf(4096, 128 * 1024 - tot)); if (r <= 0) break; out.write(buf, 0, r); tot += r }
                                scriptName = n; scriptTxt = out.toByteArray().toString(StandardCharsets.UTF_8)
                            }
                        }
                    }
                    zis.closeEntry(); e = zis.nextEntry
                }
            }
        }
        val fix = if (scriptTxt.isNotBlank()) analyzeAndFixScript(scriptName, scriptTxt) else null
        val verdict = fix?.verdict ?: if (hasPayload || images.isNotEmpty() || entries.any { it.name.contains("META-INF") }) CheckVerdict.FLASHABLE else CheckVerdict.FIXABLE
        return RomReport(fileName, uri.toString(), "", fileSize, if (hasPayload) "AOSP OTA ZIP" else "ZIP Archive", verdict, hasPayload, recEntry.isNotBlank(), recEntry, images.take(60), scripts.take(20), entries.take(300), scriptName, fix?.fixed.orEmpty(), fix?.issues ?: emptyList(), fix?.diffs ?: emptyList(), "ZIP checked (${entries.size} entries).")
    }

    private fun inspectTar(context: Context, uri: Uri, fileName: String, fileSize: Long, gzipped: Boolean): RomReport {
        val entries = mutableListOf<ArchiveEntry>(); val images = mutableListOf<String>(); val scripts = mutableListOf<String>()
        var recEntry = ""
        context.contentResolver.openInputStream(uri)?.use { raw ->
            val stream: InputStream = if (gzipped) GZIPInputStream(BufferedInputStream(raw)) else BufferedInputStream(raw)
            stream.use { tar ->
                val hdr = ByteArray(512); var count = 0
                while (count < 400) {
                    if (readFully(tar, hdr) < 512 || hdr.all { it == 0.toByte() }) break
                    val n = tarStr(hdr, 0, 100); val sz = tarOct(hdr, 124, 12); val isDir = hdr[156].toInt().toChar() == '5' || n.endsWith("/")
                    entries += ArchiveEntry(n, sz, isDir); count++
                    val b = n.substringAfterLast('/').lowercase()
                    if (!isDir) {
                        if (b == "recovery.img" && recEntry.isBlank()) recEntry = n
                        if (b.endsWith(".img")) images += n
                        if (b.endsWith(".sh") || b.endsWith(".bat")) scripts += n
                    }
                    skipBytes(tar, sz); val rem = sz % 512L; if (rem != 0L) skipBytes(tar, 512L - rem)
                }
            }
        }
        return RomReport(fileName, uri.toString(), "", fileSize, if (gzipped) "Fastboot TGZ" else "TAR", if (images.isNotEmpty()) CheckVerdict.FLASHABLE else CheckVerdict.UNSAFE, false, recEntry.isNotBlank(), recEntry, images.take(60), scripts.take(20), entries.take(300), summary = "TAR inspected: ${images.size} .img, ${scripts.size} scripts.")
    }

    fun extractEntry(context: Context, uri: Uri, archiveName: String, entryName: String): Pair<Boolean, String> {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: File(context.filesDir, "flasher")
        val outDir = File(base, "Flasher/extracted").apply { mkdirs() }
        val outFile = File(outDir, entryName.substringAfterLast('/').ifBlank { "file.bin" })
        val low = archiveName.lowercase()
        return runCatching {
            if (low.endsWith(".zip")) {
                context.contentResolver.openInputStream(uri)?.use { raw ->
                    ZipInputStream(BufferedInputStream(raw)).use { zis ->
                        var e = zis.nextEntry
                        while (e != null) {
                            if (e.name == entryName && !e.isDirectory) { FileOutputStream(outFile).use { zis.copyTo(it, 64 * 1024) }; return true to outFile.absolutePath }
                            zis.closeEntry(); e = zis.nextEntry
                        }
                    }
                }
            } else if (low.endsWith(".tgz") || low.endsWith(".tar.gz") || low.endsWith(".tar")) {
                val gz = low.endsWith(".tgz") || low.endsWith(".tar.gz")
                context.contentResolver.openInputStream(uri)?.use { raw ->
                    val s: InputStream = if (gz) GZIPInputStream(BufferedInputStream(raw)) else BufferedInputStream(raw)
                    s.use { tar ->
                        val hdr = ByteArray(512)
                        while (true) {
                            if (readFully(tar, hdr) < 512 || hdr.all { it == 0.toByte() }) break
                            val n = tarStr(hdr, 0, 100); val sz = tarOct(hdr, 124, 12)
                            if (n == entryName) { FileOutputStream(outFile).use { copyExact(tar, it, sz) }; return true to outFile.absolutePath }
                            skipBytes(tar, sz); val rem = sz % 512L; if (rem != 0L) skipBytes(tar, 512L - rem)
                        }
                    }
                }
            }
            false to "Entry not found."
        }.getOrElse { false to "Error: ${it.message}" }
    }

    private data class FixOut(val fixed: String, val issues: List<ScriptIssue>, val diffs: List<DiffLine>, val verdict: CheckVerdict)

    private fun analyzeAndFixScript(name: String, raw: String): FixOut {
        val issues = mutableListOf<ScriptIssue>(); val diffs = mutableListOf<DiffLine>()
        val isBat = name.lowercase().endsWith(".bat") || name.lowercase().endsWith(".cmd")
        var critical = false; var fixedAny = false
        val out = mutableListOf("#!/bin/sh", "# Auto-fixed by Flasher", "fastboot=\"$(command -v termux-fastboot || command -v fastboot || echo fastboot)\"")
        if (raw.contains("\r\n")) { fixedAny = true; issues += ScriptIssue(RiskLevel.LOW, "CRLF line endings", "Converted to POSIX LF.") }
        if (isBat) { fixedAny = true; issues += ScriptIssue(RiskLevel.MEDIUM, "Windows .bat", "Translated fastboot paths for Android.") }
        raw.replace("\r\n", "\n").replace("\r", "\n").split("\n").forEachIndexed { idx, line ->
            val ln = idx + 1; val low = line.trim().lowercase()
            when {
                low.contains("oem lock") || low.contains("flashing lock") -> {
                    critical = true; issues += ScriptIssue(RiskLevel.CRITICAL, "Bootloader LOCK detected", "Blocked to prevent bricking custom/port ROM.", ln)
                    diffs += DiffLine(DiffType.REMOVED, ln, line); diffs += DiffLine(DiffType.ADDED, ln, "# [BLOCKED] $line"); out += "# [BLOCKED] $line"
                }
                low.contains("erase persist") || low.contains("erase efs") || low.contains("erase modemst") -> {
                    critical = true; issues += ScriptIssue(RiskLevel.CRITICAL, "EFS/IMEI erase detected", "Blocked to prevent IMEI loss.", ln)
                    diffs += DiffLine(DiffType.REMOVED, ln, line); diffs += DiffLine(DiffType.ADDED, ln, "# [BLOCKED] $line"); out += "# [BLOCKED] $line"
                }
                isBat && (low.startsWith("@echo") || low == "pause" || low.startsWith("color ")) -> { fixedAny = true; diffs += DiffLine(DiffType.REMOVED, ln, line) }
                else -> {
                    var u = line.replace("fastboot.exe", "\$fastboot").replace("./bin/linux/fastboot", "\$fastboot").replace("./fastboot", "\$fastboot").replace("%~dp0", "./")
                    if (isBat && u.contains("\\")) u = u.replace("\\", "/")
                    if (u != line) { fixedAny = true; diffs += DiffLine(DiffType.REMOVED, ln, line); diffs += DiffLine(DiffType.ADDED, ln, u) }
                    else if (diffs.size < 25 && low.isNotBlank()) diffs += DiffLine(DiffType.CONTEXT, ln, line)
                    out += u
                }
            }
        }
        val verdict = when { critical -> CheckVerdict.UNSAFE; fixedAny -> CheckVerdict.FIXABLE; else -> CheckVerdict.FLASHABLE }
        return FixOut(out.joinToString("\n"), issues, diffs.take(100), verdict)
    }

    suspend fun searchRoms(query: String, onlyType: String): List<FinderItem> = withContext(Dispatchers.IO) {
        val q = query.trim(); if (q.isEmpty()) return@withContext emptyList()
        val enc = URLEncoder.encode(q, "UTF-8"); val list = mutableListOf<FinderItem>()
        if (onlyType != "STOCK" && q.none { it == ' ' }) {
            runCatching {
                val arr = JSONArray(httpGet("https://download.lineageos.org/api/v2/devices/${q.lowercase()}/builds"))
                if (arr.length() > 0) {
                    val b = arr.getJSONObject(0)
                    val url = b.optJSONArray("files")?.optJSONObject(0)?.optString("url")?.takeIf { it.isNotBlank() } ?: "https://download.lineageos.org/devices/${q.lowercase()}/builds"
                    list += FinderItem("los-$q", "LineageOS ${b.optString("version")} ($q)", "LineageOS API", "AOSP", b.optString("version"), url, "Verified official build.", true)
                }
            }
        }
        if (onlyType != "AOSP") {
            list += FinderItem("xm-$q", "Xiaomi / Redmi / POCO ($q)", "xmfirmwareupdater.com", "Stock", "HyperOS / MIUI", "https://xmfirmwareupdater.com/hyperos/${q.lowercase().replace(" ", "")}/", "Verify exact codename & region.", true)
            list += FinderItem("px-$q", "Google Pixel Factory Images", "developers.google.com", "Stock", "Official", "https://developers.google.com/android/images", "Official fastboot & OTA.", true)
        }
        if (onlyType != "STOCK") {
            list += FinderItem("pos", "PixelOS Official", "pixelos.net", "AOSP", "A14/A15", "https://pixelos.net/download", "Clean AOSP ROM builds.", true)
            list += FinderItem("evox", "Evolution X Official", "evolution-x.org", "AOSP", "A14/A15", "https://evolution-x.org/devices", "Check flash instructions.", true)
            list += FinderItem("crd", "crDroid Official", "crdroid.net", "AOSP", "A14/A15", "https://crdroid.net/downloads", "Official builds & GApps.", true)
        }
        runCatching {
            val items = JSONObject(httpGet("https://api.github.com/search/repositories?q=$enc+rom&sort=stars&per_page=3")).optJSONArray("items") ?: JSONArray()
            for (i in 0 until items.length()) {
                val r = items.getJSONObject(i)
                list += FinderItem("gh-${r.optLong("id")}", r.optString("full_name"), "github.com", "GitHub", "${r.optInt("stargazers_count")}★", r.optString("html_url"), r.optString("description"), false)
            }
        }
        list
    }

    private fun splitShellArgs(s: String): List<String> {
        val out = mutableListOf<String>(); val cur = StringBuilder(); var quote: Char? = null
        for (c in s) {
            if (quote != null) { if (c == quote) quote = null else cur.append(c) }
            else if (c == '\'' || c == '"') quote = c
            else if (c.isWhitespace()) { if (cur.isNotEmpty()) { out += cur.toString(); cur.clear() } }
            else cur.append(c)
        }
        if (cur.isNotEmpty()) out += cur.toString()
        return out
    }

    private fun httpGet(u: String): String {
        val c = (URL(u).openConnection() as HttpURLConnection).apply { connectTimeout = 8000; readTimeout = 8000; setRequestProperty("User-Agent", "Flasher/2.1") }
        return try { (if (c.responseCode in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: "" } finally { c.disconnect() }
    }

    private fun queryMeta(ctx: Context, uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "file"; var size = 0L
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = c.getString(it) ?: name }
                c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 }?.let { size = c.getLong(it) }
            }
        }
        return name to size
    }

    private fun readFully(s: InputStream, b: ByteArray): Int {
        var off = 0
        while (off < b.size) { val r = s.read(b, off, b.size - off); if (r < 0) break; off += r }
        return off
    }
    private fun tarStr(b: ByteArray, st: Int, len: Int): String { var end = st; while (end < st + len && b[end] != 0.toByte()) end++; return String(b, st, end - st, StandardCharsets.US_ASCII).trim() }
    private fun tarOct(b: ByteArray, st: Int, len: Int) = tarStr(b, st, len).toLongOrNull(8) ?: 0L
    private fun skipBytes(s: InputStream, n: Long) { var rem = n; val buf = ByteArray(8192); while (rem > 0) { val r = s.read(buf, 0, minOf(rem, 8192L).toInt()); if (r <= 0) break; rem -= r } }
    private fun copyExact(s: InputStream, o: FileOutputStream, n: Long) { var rem = n; val buf = ByteArray(64 * 1024); while (rem > 0) { val r = s.read(buf, 0, minOf(rem, buf.size.toLong()).toInt()); if (r <= 0) break; o.write(buf, 0, r); rem -= r } }
}
