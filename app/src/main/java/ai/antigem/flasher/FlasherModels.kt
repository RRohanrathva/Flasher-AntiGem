package ai.antigem.flasher

enum class FlashMode(val label: String) {
    AOSP_AUTO("AOSP Auto"),
    HYBRID_PORT("Hybrid / Port"),
    STOCK_ROM("Stock ROM"),
    SINGLE_IMAGE("Image (.img)"),
    DEBLOAT("Debloat"),
    UNLOCK_BL("Unlock BL"),
    GITHUB_ADD("GitHub Add"),
    FINDER("ROM Finder"),
    EXTRACTOR("Extractor"),
    GAPPS("GApps"),
    MODULE("Module"),
    ROOT_UNROOT("Root / Unroot"),
    TOOLS("Tools")
}

enum class AospStage(val step: Int, val label: String) {
    IDLE(0, "Pick ROM ZIP"),
    PREPARING(1, "Preparing & checking ROM"),
    READY(1, "Prepared — ready to flash"),
    FLASHING_RECOVERY(2, "Flashing recovery image"),
    REBOOTING_RECOVERY(3, "Rebooting to recovery"),
    WAITING_SIDELOAD(4, "Waiting for Sideload mode..."),
    SIDELOADING(5, "Auto-sideloading ROM..."),
    DONE(6, "AOSP ROM flashed!"),
    FAILED(-1, "Stopped / Failed")
}

enum class RiskLevel { LOW, MEDIUM, CRITICAL }
enum class CheckVerdict { IDLE, FLASHABLE, FIXABLE, UNSAFE }
enum class DiffType { CONTEXT, REMOVED, ADDED }

data class CommandRunResult(
    val title: String,
    val command: String,
    val exitCode: Int,
    val durationMs: Long,
    val outputTail: String,
    val succeeded: Boolean = exitCode == 0
)

data class DiffLine(val type: DiffType, val lineNumber: Int, val text: String)

data class ScriptIssue(
    val severity: RiskLevel,
    val title: String,
    val explanation: String,
    val lineNumber: Int? = null
)

data class ArchiveEntry(val name: String, val sizeBytes: Long, val isDirectory: Boolean)

data class RomReport(
    val fileName: String = "",
    val uriString: String = "",
    val localPath: String = "",
    val sizeBytes: Long = 0L,
    val archiveType: String = "",
    val verdict: CheckVerdict = CheckVerdict.IDLE,
    val hasPayloadBin: Boolean = false,
    val hasRecoveryImg: Boolean = false,
    val recoveryEntryName: String = "",
    val images: List<String> = emptyList(),
    val scripts: List<String> = emptyList(),
    val entries: List<ArchiveEntry> = emptyList(),
    val originalScriptName: String = "",
    val fixedScriptText: String = "",
    val issues: List<ScriptIssue> = emptyList(),
    val diffLines: List<DiffLine> = emptyList(),
    val summary: String = "",
    val fixApproved: Boolean = false
)

data class FinderItem(
    val id: String,
    val title: String,
    val source: String,
    val type: String,
    val version: String,
    val url: String,
    val notes: String,
    val official: Boolean
)

data class ToolPack(
    val id: String,
    val name: String,
    val isBrand: Boolean,
    val description: String,
    val installCmd: String,
    val verifyCmd: String,
    val uninstallCmd: String,
    val badge: String? = null,
    val note: String? = null
)

data class UsbDeviceSnapshot(
    val connected: Boolean = false,
    val name: String = "",
    val mode: String = "NONE",
    val codename: String = "",
    val slot: String = "",
    val unlocked: Boolean? = null,
    val batteryPercent: Int? = null,
    val adbMode: String = "", // "", "device", "recovery", "sideload"
    val nativeUsbReady: Boolean = false
)

data class BloatPackage(
    val packageName: String,
    val label: String,
    val brand: String,
    val category: String,
    val safeToRemove: Boolean = true,
    val removed: Boolean = false
)

data class GitHubRepoPreview(
    val repoUrl: String,
    val fullName: String,
    val description: String,
    val hasSkillMd: Boolean,
    val skillContent: String,
    val installCommand: String,
    val scriptPreview: String,
    val warnings: List<String>
)

data class AiPlannedAction(
    val instruction: String,
    val summary: String,
    val commands: List<String>,
    val risk: RiskLevel,
    val noReboot: Boolean = false
)
