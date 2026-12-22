package ai.antigem.flasher

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.antigem.theme.QuotaGreen
import kotlinx.coroutines.launch
import java.util.Locale

private val BgRoot = Color(0xFF121212)
private val BgCard = Color(0xFF1C1C1C)
private val BgCardAlt = Color(0xFF232323)
private val BorderCol = Color(0xFF2E2E2E)
private val AmberAccent = Color(0xFFD98A4E)
private val BlueChip = Color(0xFF5AA9F4)
private val VioletAi = Color(0xFFC084FC)
private val RedErr = Color(0xFFEF5350)

@Composable
fun FlasherScreen(
    isVisible: Boolean,
    onClose: () -> Unit,
    onOpenTerminal: () -> Unit,
    onOpenBrowser: (String) -> Unit,
    onOpenGitHubSettings: () -> Unit,
    onSendToChat: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by FlasherEngine.state.collectAsState()

    var mode by remember { mutableStateOf(FlashMode.AOSP_AUTO) }
    var partition by remember { mutableStateOf("boot") }
    var stockMode by remember { mutableStateOf("flash_all.sh") }
    var confirmPlan by remember { mutableStateOf<Pair<String, String>?>(null) }
    var aiPrompt by remember { mutableStateOf("") }
    var ghUrlInput by remember { mutableStateOf("") }
    var finderQuery by remember { mutableStateOf("") }
    var finderResults by remember { mutableStateOf<List<FinderItem>>(emptyList()) }
    var finderLoading by remember { mutableStateOf(false) }

    LaunchedEffect(isVisible) {
        if (isVisible) {
            FlasherEngine.scanUsbAndAdb(context)
            FlasherEngine.refreshInstalledTools(context)
        }
    }

    val romPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) FlasherEngine.pickAndPrepareRom(context, uri, autoCopyForCli = (mode != FlashMode.EXTRACTOR))
    }
    val recoveryPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) FlasherEngine.pickRecoveryImage(context, uri)
    }

    Column(Modifier.fillMaxSize().background(BgRoot)) {
        // Header
        Row(
            Modifier.fillMaxWidth().background(Color(0xFF161616)).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Outlined.ArrowBack, "Back", tint = Color.White)
            }
            Spacer(Modifier.width(4.dp))
            Text("Flasher", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Row(
                Modifier.clip(RoundedCornerShape(999.dp))
                    .background(if (state.device.connected) QuotaGreen.copy(alpha = 0.14f) else BgCardAlt)
                    .border(1.dp, if (state.device.connected) QuotaGreen.copy(alpha = 0.5f) else BorderCol, RoundedCornerShape(999.dp))
                    .clickable { FlasherEngine.scanUsbAndAdb(context) }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(if (state.device.connected) QuotaGreen else AmberAccent))
                Spacer(Modifier.width(6.dp))
                Text(
                    if (state.device.connected) "${state.device.codename.ifBlank { state.device.mode }}${if (state.device.nativeUsbReady) " · USB" else ""}" else "Scan OTG",
                    color = if (state.device.connected) QuotaGreen else Color(0xFFBDBDBD),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
            Spacer(Modifier.width(6.dp))
            IconButton(onClick = onOpenTerminal, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Outlined.Terminal, "Terminal", tint = AmberAccent, modifier = Modifier.size(20.dp))
            }
        }
        HorizontalDivider(color = BorderCol)

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // AI Exact Instruction Input (does EXACTLY what you ask, e.g. "only flash recovery, no reboot")
            FlashCard(border = VioletAi.copy(alpha = 0.5f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.AutoAwesome, null, tint = VioletAi, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Instruct AI (Exact Steps)", color = VioletAi, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        onSendToChat("Device: ${state.device.mode} ${state.device.codename}\nFile: ${state.romReport.fileName}\nMode: ${mode.label}\nLogs:\n${state.liveLog.takeLast(8).joinToString("\n")}")
                    }) { Text("Full Chat", color = BlueChip, fontSize = 11.sp) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = aiPrompt,
                        onValueChange = { aiPrompt = it },
                        placeholder = { Text("e.g. only flash recovery, no reboot", fontSize = 11.5.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(6.dp))
                    Button(
                        enabled = aiPrompt.isNotBlank(),
                        onClick = { FlasherEngine.planFromInstruction(aiPrompt) },
                        colors = ButtonDefaults.buttonColors(containerColor = VioletAi, contentColor = Color.Black)
                    ) { Text("Plan", fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                }
                Text(state.aiMonitorText, color = Color(0xFFD0D0D0), fontSize = 11.sp, lineHeight = 15.sp)

                state.plannedAction?.let { plan ->
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFF14111A))
                            .border(1.dp, if (plan.risk == RiskLevel.CRITICAL) RedErr else VioletAi.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(plan.summary, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        plan.commands.forEachIndexed { idx, c ->
                            Text("${idx + 1}. $c", color = BlueChip, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { FlasherEngine.executePlannedAction(context) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (plan.risk == RiskLevel.CRITICAL) RedErr else QuotaGreen,
                                    contentColor = if (plan.risk == RiskLevel.CRITICAL) Color.White else Color.Black
                                )
                            ) { Text("Run Exact Plan", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
                            OutlinedButton(onClick = { FlasherEngine.dismissPlannedAction() }) { Text("Cancel", fontSize = 11.sp) }
                        }
                    }
                }
            }

            // Last Command Pass/Fail Status Banner
            state.lastResult?.let { res ->
                val ok = res.succeeded
                val col = if (ok) QuotaGreen else RedErr
                val secs = String.format(Locale.US, "%.1fs", res.durationMs / 1000.0)
                FlashCard(border = col.copy(alpha = 0.65f), bg = col.copy(alpha = 0.08f)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (ok) "✅ SUCCESS · ${res.title}" else "❌ FAILED · ${res.title}",
                            color = col, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)
                        )
                        Text("exit ${res.exitCode} · $secs", color = col, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    }
                    Text("$ ${res.command}", color = Color(0xFFBDBDBD), fontSize = 10.5.sp, fontFamily = FontFamily.Monospace, maxLines = 2)
                }
            }

            // Active Mode Card
            when (mode) {
                FlashMode.AOSP_AUTO -> AospAutoCard(
                    state = state,
                    onPickRom = { romPicker.launch(arrayOf("*/*")) },
                    onPickRecovery = { recoveryPicker.launch(arrayOf("*/*")) },
                    onStart = { flashRec -> FlasherEngine.startAospAutoFlash(context, flashRec) },
                    onStop = { FlasherEngine.cancelActiveJob(context) }
                )
                FlashMode.HYBRID_PORT -> HybridPortCard(
                    state = state,
                    onPick = { romPicker.launch(arrayOf("*/*")) },
                    onApproveFix = { FlasherEngine.approveFix() },
                    onRunFixed = { confirmPlan = "Run Fixed Hybrid Script" to "bash '${state.romReport.localPath}'" }
                )
                FlashMode.STOCK_ROM -> FlashCard {
                    CardTitle("Mi / Stock Fastboot ROM", AmberAccent)
                    Text("3 Mi Flash options — Clean All & Save Data keep bootloader UNLOCKED.", color = Color(0xFFAAAAAA), fontSize = 11.5.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "flash_all.sh" to "Clean All (Unlocked)",
                            "flash_all_except_data_storage.sh" to "Save User Data",
                            "flash_all_lock.sh" to "Clean All & Lock ⚠️"
                        ).forEach { (k, lbl) ->
                            ModePill(lbl, stockMode == k, if (k.contains("lock")) RedErr else AmberAccent) { stockMode = k }
                        }
                    }
                    if (stockMode.contains("lock")) {
                        Text("⚠ WARNING: Clean & Lock bricks if ROM region (IN/Global/CN) differs from phone hardware!", color = RedErr, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AmberButton("Pick Stock ROM") { romPicker.launch(arrayOf("*/*")) }
                        OutlinedButton(onClick = { confirmPlan = "Mi Stock Flash ($stockMode)" to "bash $stockMode" }) {
                            Text("Flash Stock", color = if (stockMode.contains("lock")) RedErr else AmberAccent, fontSize = 12.sp)
                        }
                    }
                }
                FlashMode.SINGLE_IMAGE -> FlashCard {
                    CardTitle("Flash Single Image (Native USB + Sparse)", BlueChip)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("boot", "init_boot", "vendor_boot", "recovery", "dtbo", "vbmeta", "super").forEach { p ->
                            ModePill(p, partition == p, BlueChip) { partition = p }
                        }
                    }
                    if (state.romReport.fileName.isNotBlank()) Text("File: ${state.romReport.fileName}", color = Color.White, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AmberButton("Pick .img") { romPicker.launch(arrayOf("*/*")) }
                        Button(
                            enabled = state.romReport.localPath.isNotBlank(),
                            onClick = { confirmPlan = "Flash $partition.img (No Reboot)" to "fastboot flash $partition '${state.romReport.localPath}'" },
                            colors = ButtonDefaults.buttonColors(containerColor = QuotaGreen, contentColor = Color.Black)
                        ) { Text("Flash $partition", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    }
                }
                FlashMode.DEBLOAT -> DebloatCard(
                    state = state,
                    onScan = { FlasherEngine.scanInstalledPackages(context) },
                    onToggle = { pkg, remove -> FlasherEngine.debloatOrRestore(context, pkg, remove) }
                )
                FlashMode.UNLOCK_BL -> BootloaderUnlockCard(
                    onRunCmd = { title, cmd -> confirmPlan = title to cmd },
                    onOpenUrl = { url -> onOpenBrowser(url) }
                )
                FlashMode.GITHUB_ADD -> GitHubLinkImporterCard(
                    urlInput = ghUrlInput,
                    onUrlChange = { ghUrlInput = it },
                    preview = state.githubPreview,
                    imported = state.importedTools,
                    onInspect = { FlasherEngine.inspectGitHubLink(ghUrlInput) },
                    onInstall = { FlasherEngine.installInspectedGitHubTool(context) },
                    onRunImported = { item -> confirmPlan = "Run ${item.fullName}" to item.installCommand }
                )
                FlashMode.FINDER -> FlashCard {
                    CardTitle("Stock & AOSP ROM Finder", BlueChip)
                    OutlinedTextField(value = finderQuery, onValueChange = { finderQuery = it }, placeholder = { Text("Codename or phone (e.g. garnet, husky)", fontSize = 12.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AmberButton(if (finderLoading) "Searching..." else "Search ROMs") {
                            finderLoading = true
                            scope.launch { finderResults = FlasherEngine.searchRoms(finderQuery.ifBlank { state.device.codename }, "ALL"); finderLoading = false }
                        }
                        if (state.device.codename.isNotBlank()) {
                            OutlinedButton(onClick = {
                                finderQuery = state.device.codename; finderLoading = true
                                scope.launch { finderResults = FlasherEngine.searchRoms(state.device.codename, "ALL"); finderLoading = false }
                            }) { Text("Match ${state.device.codename}", color = QuotaGreen, fontSize = 11.sp) }
                        }
                    }
                    finderResults.forEach { item ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(BgCardAlt).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(item.title, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                Text("${item.source} · ${item.type} · ${item.version}", color = Color(0xFFAAAAAA), fontSize = 10.5.sp)
                            }
                            TextButton(onClick = { onOpenBrowser(item.url) }) { Text("Open", color = BlueChip, fontSize = 11.sp) }
                        }
                    }
                }
                FlashMode.EXTRACTOR -> FlashCard {
                    CardTitle("ROM Extractor (Single File Picker)", AmberAccent)
                    AmberButton("Open ZIP / TGZ / TAR") { romPicker.launch(arrayOf("*/*")) }
                    state.romReport.entries.filter { !it.isDirectory }.take(30).forEach { e ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(BgCardAlt).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(e.name.substringAfterLast('/'), color = Color.White, fontSize = 11.5.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            TextButton(onClick = {
                                scope.launch {
                                    val res = FlasherEngine.extractEntry(context, Uri.parse(state.romReport.uriString), state.romReport.fileName, e.name)
                                    FlasherEngine.log(if (res.first) "✅ Extracted: ${res.second}" else "❌ ${res.second}")
                                }
                            }) { Text("Extract", color = QuotaGreen, fontSize = 11.sp) }
                        }
                    }
                }
                FlashMode.GAPPS -> FlashCard {
                    CardTitle("GApps Sideload", QuotaGreen)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AmberButton("Pick GApps ZIP") { romPicker.launch(arrayOf("*/*")) }
                        Button(enabled = state.romReport.localPath.isNotBlank(), onClick = { confirmPlan = "Sideload GApps" to "adb sideload '${state.romReport.localPath}'" }, colors = ButtonDefaults.buttonColors(containerColor = QuotaGreen, contentColor = Color.Black)) {
                            Text("Sideload", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                FlashMode.MODULE -> FlashCard {
                    CardTitle("Magisk / KSU / APatch Module", QuotaGreen)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AmberButton("Pick Module ZIP") { romPicker.launch(arrayOf("*/*")) }
                        Button(enabled = state.romReport.localPath.isNotBlank(), onClick = {
                            confirmPlan = "Install Module" to "adb push '${state.romReport.localPath}' /sdcard/Download/ && su -c \"magisk --install-module '/sdcard/Download/${state.romReport.fileName}'\""
                        }, colors = ButtonDefaults.buttonColors(containerColor = QuotaGreen, contentColor = Color.Black)) { Text("Install", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    }
                }
                FlashMode.ROOT_UNROOT -> FlashCard {
                    CardTitle("1-Click Root / Unroot", AmberAccent)
                    Text("Patch boot/init_boot with Magisk/KSU/APatch & flash, or restore stock image to Unroot.", color = Color(0xFFAAAAAA), fontSize = 11.5.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AmberButton("Pick boot/init_boot") { romPicker.launch(arrayOf("*/*")) }
                        OutlinedButton(onClick = {
                            if (state.romReport.localPath.isNotBlank()) confirmPlan = "Flash init_boot" to "fastboot flash init_boot '${state.romReport.localPath}'"
                        }) { Text("Flash init_boot", color = AmberAccent, fontSize = 12.sp) }
                    }
                }
                FlashMode.TOOLS -> ToolsInstallerCard(
                    state = state,
                    onInstall = { p -> FlasherEngine.installOrRemoveTool(context, p, true) },
                    onRemove = { p -> FlasherEngine.installOrRemoveTool(context, p, false) },
                    onOpenGitHub = onOpenGitHubSettings
                )
            }

            // Live Console
            FlashCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Live Console Output", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    Row {
                        if (state.isRunning) TextButton(onClick = { FlasherEngine.cancelActiveJob(context) }) { Text("Stop", color = RedErr, fontSize = 11.sp) }
                        TextButton(onClick = { FlasherEngine.clearLog() }) { Text("Clear", color = Color(0xFF888888), fontSize = 11.sp) }
                    }
                }
                Column(
                    Modifier.fillMaxWidth().heightIn(min = 95.dp, max = 200.dp).clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF0B0B0B)).border(1.dp, BorderCol, RoundedCornerShape(10.dp))
                        .padding(8.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    state.liveLog.takeLast(60).forEach { line ->
                        val col = when {
                            line.contains("✅") || line.contains("SUCCESS") || line.startsWith("OKAY") -> QuotaGreen
                            line.contains("❌") || line.contains("FAILED") || line.startsWith("FAIL") -> RedErr
                            line.contains("⚠") -> AmberAccent
                            line.contains("$ ") -> BlueChip
                            else -> Color(0xFFBDBDBD)
                        }
                        Text(line, color = col, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace, lineHeight = 14.sp)
                    }
                }
            }
        }

        // Bottom Select-What-To-Flash Strip
        HorizontalDivider(color = BorderCol)
        Row(
            Modifier.fillMaxWidth().background(Color(0xFF161616)).horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            FlashMode.entries.forEach { item ->
                val active = item == mode
                val chipCol = when (item) {
                    FlashMode.AOSP_AUTO, FlashMode.GAPPS, FlashMode.MODULE -> QuotaGreen
                    FlashMode.FINDER, FlashMode.SINGLE_IMAGE, FlashMode.GITHUB_ADD -> BlueChip
                    FlashMode.UNLOCK_BL, FlashMode.DEBLOAT -> VioletAi
                    else -> AmberAccent
                }
                Box(
                    Modifier.clip(RoundedCornerShape(999.dp))
                        .background(if (active) chipCol.copy(alpha = 0.2f) else BgCard)
                        .border(1.dp, if (active) chipCol else BorderCol, RoundedCornerShape(999.dp))
                        .clickable { mode = item }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text(item.label, color = if (active) chipCol else Color(0xFFCCCCCC), fontSize = 11.5.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
    }

    confirmPlan?.let { (title, cmd) ->
        val critical = cmd.contains("lock", true) || cmd.contains("erase persist", true) || cmd.contains("erase efs", true)
        AlertDialog(
            onDismissRequest = { confirmPlan = null },
            containerColor = BgCard,
            title = { Text(if (critical) "⚠ Critical Command Approval" else "Approve Command", color = if (critical) RedErr else Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(title, color = AmberAccent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text("$ $cmd", fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = BlueChip)
                    if (critical) Text("This may wipe all data or brick if ROM/region mismatches!", color = RedErr, fontSize = 11.5.sp)
                }
            },
            confirmButton = {
                Button(
                    onClick = { confirmPlan = null; FlasherEngine.runTrackedCommand(context, title, cmd) },
                    colors = ButtonDefaults.buttonColors(containerColor = if (critical) RedErr else QuotaGreen, contentColor = if (critical) Color.White else Color.Black)
                ) { Text("Approve & Run", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { confirmPlan = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun DebloatCard(state: FlasherEngine.UiState, onScan: () -> Unit, onToggle: (BloatPackage, Boolean) -> Unit) {
    var filter by remember { mutableStateOf("") }
    FlashCard(border = VioletAi.copy(alpha = 0.5f)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            CardTitle("System Debloater (ADB / USB-OTG)", VioletAi)
            OutlinedButton(onClick = onScan) { Text("Scan Phone", color = QuotaGreen, fontSize = 11.sp) }
        }
        Text("Safely removes bloatware for user 0 (reversible with Restore). Critical Android packages are protected.", color = Color(0xFFAAAAAA), fontSize = 11.sp)
        OutlinedTextField(value = filter, onValueChange = { filter = it }, placeholder = { Text("Filter package or brand (Xiaomi, Ads, Google...)", fontSize = 11.5.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        state.bloatList.filter { filter.isBlank() || it.label.contains(filter, true) || it.packageName.contains(filter, true) || it.brand.contains(filter, true) }
            .take(25).forEach { pkg ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(BgCardAlt).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${pkg.label} (${pkg.brand})", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(pkg.packageName, color = Color(0xFF999999), fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                    }
                    if (pkg.removed) {
                        OutlinedButton(onClick = { onToggle(pkg, false) }) { Text("Restore", color = QuotaGreen, fontSize = 10.5.sp) }
                    } else {
                        Button(onClick = { onToggle(pkg, true) }, colors = ButtonDefaults.buttonColors(containerColor = RedErr, contentColor = Color.White)) {
                            Text("Remove", fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
    }
}

@Composable
private fun GitHubLinkImporterCard(
    urlInput: String,
    onUrlChange: (String) -> Unit,
    preview: GitHubRepoPreview?,
    imported: List<GitHubRepoPreview>,
    onInspect: () -> Unit,
    onInstall: () -> Unit,
    onRunImported: (GitHubRepoPreview) -> Unit
) {
    FlashCard(border = BlueChip.copy(alpha = 0.55f)) {
        CardTitle("Add GitHub Tool / Command / Skill by Link", BlueChip)
        Text("Paste any GitHub repo link. Flasher inspects README/SKILL.md/install.sh first, checks risks, then installs with live pass/fail status.", color = Color(0xFFAAAAAA), fontSize = 11.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = urlInput, onValueChange = onUrlChange, placeholder = { Text("https://github.com/owner/repo", fontSize = 11.5.sp) }, singleLine = true, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(6.dp))
            AmberButton("Inspect") { onInspect() }
        }
        preview?.let { p ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(BgCardAlt).padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(p.fullName, color = BlueChip, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(p.description, color = Color(0xFFCCCCCC), fontSize = 11.sp)
                if (p.hasSkillMd) Text("✓ SKILL.md detected — will also add to AI Skills!", color = QuotaGreen, fontSize = 11.sp)
                p.warnings.forEach { Text("⚠ $it", color = AmberAccent, fontSize = 11.sp) }
                Text("$ ${p.installCommand}", color = BlueChip, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace)
                Button(onClick = onInstall, colors = ButtonDefaults.buttonColors(containerColor = QuotaGreen, contentColor = Color.Black)) {
                    Text("Approve & Install", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        }
        if (imported.isNotEmpty()) {
            Text("Installed GitHub Tools (${imported.size}):", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            imported.forEach { item ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(BgCardAlt).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(item.fullName, color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { onRunImported(item) }) { Text("Update/Run", color = QuotaGreen, fontSize = 11.sp) }
                }
            }
        }
    }
}

@Composable
private fun AospAutoCard(state: FlasherEngine.UiState, onPickRom: () -> Unit, onPickRecovery: () -> Unit, onStart: (Boolean) -> Unit, onStop: () -> Unit) {
    FlashCard(border = QuotaGreen.copy(alpha = 0.5f)) {
        CardTitle("AOSP Auto Flasher (Native USB + Sideload)", QuotaGreen)
        Text("Pick ROM → Prepare → Flash recovery → Reboot recovery → Auto-start sideload when you select 'Apply from ADB'!", color = Color(0xFFB5B5B5), fontSize = 11.5.sp)
        LinearProgressIndicator(progress = { state.aospProgress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(99.dp)), color = if (state.aospStage == AospStage.FAILED) RedErr else QuotaGreen, trackColor = Color(0xFF0E0E0E))
        Text("Stage: ${state.aospStage.label} — ${state.aospStatusText}", color = if (state.aospStage == AospStage.WAITING_SIDELOAD) AmberAccent else Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        if (state.romReport.fileName.isNotBlank()) Text("ROM: ${state.romReport.fileName}", color = QuotaGreen, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (state.recoveryFileName.isNotBlank()) Text("Recovery: ${state.recoveryFileName}", color = BlueChip, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AmberButton("1. Pick ROM ZIP", onPickRom)
            OutlinedButton(onClick = onPickRecovery) { Text("Recovery .img", color = BlueChip, fontSize = 11.5.sp) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = state.romReport.localPath.isNotBlank() && !state.isRunning, onClick = { onStart(state.recoveryLocalPath.isNotBlank()) }, colors = ButtonDefaults.buttonColors(containerColor = QuotaGreen, contentColor = Color.Black), modifier = Modifier.weight(1f)) {
                Text("Start AOSP Auto Flash", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
            if (state.isRunning) Button(onClick = onStop, colors = ButtonDefaults.buttonColors(containerColor = RedErr)) { Text("Stop", fontSize = 12.sp) }
        }
    }
}

@Composable
private fun HybridPortCard(state: FlasherEngine.UiState, onPick: () -> Unit, onApproveFix: () -> Unit, onRunFixed: () -> Unit) {
    val r = state.romReport
    FlashCard(border = AmberAccent.copy(alpha = 0.55f)) {
        CardTitle("Hybrid / Port ROM Checker & Auto-Fix", AmberAccent)
        AmberButton("Pick Hybrid ROM / Script", onPick)
        if (r.fileName.isNotBlank()) {
            Text("${r.fileName} — Verdict: ${r.verdict.name} (${r.issues.size} issues)", color = AmberAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            r.issues.forEach { Text("• ${it.title}: ${it.explanation}", color = Color(0xFFCCCCCC), fontSize = 11.sp) }
            if (r.diffLines.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().heightIn(max = 120.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF0C0C0C)).padding(6.dp).verticalScroll(rememberScrollState())) {
                    r.diffLines.forEach { d ->
                        val c = when (d.type) { DiffType.REMOVED -> RedErr; DiffType.ADDED -> QuotaGreen; DiffType.CONTEXT -> Color(0xFF777777) }
                        Text("${if (d.type == DiffType.REMOVED) "- " else if (d.type == DiffType.ADDED) "+ " else "  "}${d.text}", color = c, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (r.fixedScriptText.isNotBlank() && !r.fixApproved) Button(onClick = onApproveFix, colors = ButtonDefaults.buttonColors(containerColor = QuotaGreen, contentColor = Color.Black)) { Text("Approve Auto-Fix", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
                OutlinedButton(enabled = r.localPath.isNotBlank(), onClick = onRunFixed) { Text("Run After Approval", color = AmberAccent, fontSize = 11.5.sp) }
            }
        }
    }
}

@Composable
private fun BootloaderUnlockCard(onRunCmd: (String, String) -> Unit, onOpenUrl: (String) -> Unit) {
    FlashCard(border = VioletAi.copy(alpha = 0.55f)) {
        CardTitle("Bootloader Unlock Hub (Signup & OTG)", VioletAi)
        Text("Warning: Unlocking bootloader wipes all user data!", color = AmberAccent, fontSize = 11.5.sp)
        Text("Xiaomi / Redmi / POCO (Account Signup + MiTool):", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            OutlinedButton(onClick = { onOpenUrl("https://account.xiaomi.com/") }) { Text("Xiaomi Sign In", color = AmberAccent, fontSize = 11.sp) }
            OutlinedButton(onClick = { onRunCmd("Apply Mi Unlock", "miapply") }) { Text("miapply", color = VioletAi, fontSize = 11.sp) }
            OutlinedButton(onClick = { onRunCmd("Unlock Xiaomi BL", "miunlock") }) { Text("miunlock", color = QuotaGreen, fontSize = 11.sp) }
        }
        HorizontalDivider(color = BorderCol)
        Text("Pixel / OnePlus / Nothing / Motorola (Native USB Fastboot):", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            Button(onClick = { onRunCmd("Fastboot Flashing Unlock", "fastboot flashing unlock") }, colors = ButtonDefaults.buttonColors(containerColor = AmberAccent, contentColor = Color.Black)) { Text("flashing unlock", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
            OutlinedButton(onClick = { onRunCmd("Fastboot OEM Unlock", "fastboot oem unlock") }) { Text("oem unlock", color = AmberAccent, fontSize = 11.sp) }
            OutlinedButton(onClick = { onOpenUrl("https://en-us.support.motorola.com/app/standalone/bootloader/unlock-your-device-a") }) { Text("Moto Signup", color = BlueChip, fontSize = 11.sp) }
        }
    }
}

@Composable
private fun ToolsInstallerCard(state: FlasherEngine.UiState, onInstall: (ToolPack) -> Unit, onRemove: (ToolPack) -> Unit, onOpenGitHub: () -> Unit) {
    FlashCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            CardTitle("Core Tools & Brand Packs", AmberAccent)
            TextButton(onClick = onOpenGitHub) { Text("GitHub Login >", color = BlueChip, fontSize = 11.sp) }
        }
        (FlasherEngine.coreTools + FlasherEngine.brandPacks).forEach { pack ->
            val ok = state.toolInstalledMap[pack.id] == true
            val busy = state.toolBusyId == pack.id
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(BgCardAlt).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(pack.name, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(pack.note ?: pack.description, color = if (pack.note != null) AmberAccent else Color(0xFFAAAAAA), fontSize = 10.5.sp)
                }
                Spacer(Modifier.width(8.dp))
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = AmberAccent, strokeWidth = 2.dp)
                else if (ok) OutlinedButton(onClick = { onRemove(pack) }) { Text("Installed ✓", color = QuotaGreen, fontSize = 10.5.sp) }
                else Button(onClick = { onInstall(pack) }, colors = ButtonDefaults.buttonColors(containerColor = AmberAccent, contentColor = Color.Black)) { Text("Install", fontSize = 10.5.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable private fun FlashCard(border: Color = BorderCol, bg: Color = BgCard, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = bg, border = BorderStroke(1.dp, border)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}
@Composable private fun CardTitle(text: String, color: Color) { Text(text, color = color, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
@Composable private fun AmberButton(text: String, onClick: () -> Unit) {
    Button(onClick = onClick, colors = ButtonDefaults.buttonColors(containerColor = AmberAccent, contentColor = Color.Black)) { Text(text, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
}
@Composable private fun ModePill(label: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(999.dp)).background(if (selected) accent.copy(alpha = 0.2f) else BgCardAlt)
            .border(1.dp, if (selected) accent else BorderCol, RoundedCornerShape(999.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 5.dp)
    ) { Text(label, color = if (selected) accent else Color(0xFFCCCCCC), fontSize = 11.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal) }
}
