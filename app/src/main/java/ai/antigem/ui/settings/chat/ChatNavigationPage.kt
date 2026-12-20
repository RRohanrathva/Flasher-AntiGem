package ai.antigem.ui.settings.chat

import ai.antigem.data.preferences.AuthPreferences
import ai.antigem.i18n.L
import ai.antigem.theme.ModernUi
import ai.antigem.ui.settings.*
import ai.antigem.ui.settings.components.*
import ai.antigem.ui.settings.SettingsSection.*
import ai.antigem.ui.components.AgentLogo
import ai.antigem.ui.components.ChatActionIcon
import ai.antigem.ui.components.NewChatIconSize
import ai.antigem.ui.components.ChatActionSlot
import ai.antigem.ui.components.UsageMetric
import androidx.compose.ui.semantics.*
import ai.antigem.domain.model.AgentKind
import ai.antigem.data.preferences.ReplyCostSetting
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import ai.antigem.ui.settings.search.SearchableSetting
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.sp
import ai.antigem.ui.components.LocalTalkBackOn
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChatNavigationPage(
    floating: Boolean,
    telemetry: Boolean,
    section: SettingsSection,
    chatHeaderItems: List<String>,
    onSetChatHeaderItems: (List<String>) -> Unit,
    groupAgentSteps: Boolean,
    onToggleGroupAgentSteps: (Boolean) -> Unit,
    groupStepsMin: Int,
    onSetGroupStepsMin: (Int) -> Unit,
    showMessageStats: Boolean,
    onToggleShowMessageStats: (Boolean) -> Unit
) {
    if (section == AGENT_STEPS) {
        ai.antigem.ui.settings.search.searchDependency(!groupAgentSteps,
            "settings.dialog.groupAgentSteps", L.settings.dialog.groupAgentSteps) { it == "settings.dialog.foldAfterStepsInARow" }
    }
    if (section == AGENT_STEPS) ai.antigem.ui.settings.search.searchDependency(!groupAgentSteps || groupStepsMin > 3,
        "settings.dialog.groupAgentSteps", L.settings.dialog.groupAgentSteps) { it == "settings.alpha.tryExpand" }
    if (section == CHAT_LINKS) {
        LinkSettings()
        return
    }
    val cost = section == MESSAGE_DETAILS && ReplyCostSetting.show.homeValue()
    SettingsForm {
        if (section == MESSAGE_DETAILS) part("reply", "sample") {
            SettingsPreview {
                Text(L.settings.eta.answer)
                if (showMessageStats) {
                    val duration = ai.antigem.ui.components.formatDuration(2000L)
                    val price = if (cost) ai.antigem.ui.components.formatCost(.003) else null
                    val description = listOfNotNull(L.components.a11y.tokenUsage(96, 32),
                        L.components.tokenUsageDetails.cacheRead + " 48", duration, price).joinToString(", ")
                    FlowRow(Modifier.clearAndSetSemantics { contentDescription = description },
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        UsageMetric(Icons.Outlined.ArrowDownward, "96")
                        UsageMetric(Icons.Outlined.ArrowUpward, "32")
                        UsageMetric(Icons.Outlined.Bolt, "48")
                        UsageMetric(Icons.Outlined.Schedule, duration)
                        if (price != null) Text(price, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
        if (section == AGENT_STEPS) part("actions", "sample", "settings.alpha.tryExpand") {
            SettingsCardRow {
                SettingsGroupLabel(L.settings.alpha.preview)
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val actions = listOf(L.settings.personal.read, L.settings.personal.find, L.settings.personal.write)
                    val folded = groupAgentSteps && groupStepsMin <= actions.size
                    var expanded by remember(groupAgentSteps, groupStepsMin) { mutableStateOf(false) }
                    if (folded) Text(L.settings.personal.threeSteps)
                    if (!folded || expanded) actions.forEach { Text(it) }
                    if (folded) SearchableSetting(SettingsSection.AGENT_STEPS, L.settings.alpha.tryExpand) {
                        TextButton({ expanded = !expanded }) { Text(if (expanded) L.settings.alpha.collapse else L.settings.alpha.tryExpand) }
                    } else if (groupAgentSteps) Text(L.settings.alpha.folds(groupStepsMin), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (section == CHAT_HEADER) part("headerSample", "preview") {
            SettingsPreview { HeaderSample(chatHeaderItems, floating, telemetry) }
        }
        if (section == AGENT_PICKER) part("picker", "choices", "settings.modern.picker") {
            SearchableSetting(SettingsSection.AGENT_PICKER, L.settings.modern.picker, keywords = "compact switch agents icon row") {
                SettingsCardRow {
                    listOf(true, false).forEach { compact ->
                        if (!compact) SettingsRule()
                        VisualChoice(if (compact) L.settings.modern.compact else L.settings.modern.row,
                            ModernUi.compact == compact, { ModernUi.useCompactPicker(compact) }) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Outlined.Menu, null, Modifier.size(18.dp))
                                AgentLogo(AgentKind.CLAUDE, Modifier.size(20.dp))
                                if (compact) {
                                    Text(L.common.claude, style = MaterialTheme.typography.labelSmall)
                                    Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.size(16.dp))
                                } else {
                                    Icon(Icons.Outlined.Check, null, Modifier.size(16.dp))
                                    AgentLogo(AgentKind.CODEX, Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
        if (section == CHAT_SIDEBAR) part("sidebarPreview", "preview") {
            SettingsPreview {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AgentLogo(AgentKind.CLAUDE, Modifier.size(20.dp), monochrome = ModernUi.monochromeFilters)
                    Text(L.common.claude, style = MaterialTheme.typography.labelMedium)
                }
                SessionSample(false)
                SessionSample(true)
            }
        }
        if (section == CHAT_SIDEBAR) part("sidebar", "choices", "settings.modern.filterIcons", "settings.modern.markers") {
            SettingsCardRow {
                SearchableSetting(SettingsSection.CHAT_SIDEBAR, L.settings.modern.filterIcons, keywords = "sidebar agent filters color monochrome black white grayscale logos") {
                    SettingsChoice(
                        L.settings.modern.filterIcons, ModernUi.monochromeFilters,
                        listOf(false to L.settings.modern.color, true to L.settings.modern.mono),
                        ModernUi::useMonochromeFilters
                    )
                }
                SettingsRule()
                SearchableSetting(SettingsSection.CHAT_SIDEBAR, L.settings.modern.markers, keywords = "sessions drawer history logo icons names hide") {
                    SettingsChoice(
                        L.settings.modern.markers, ModernUi.marker,
                        listOf(
                            ModernUi.Marker.MONO to L.settings.modern.mono,
                            ModernUi.Marker.COLOR to L.settings.modern.color,
                            ModernUi.Marker.NAME to L.settings.modern.names,
                            ModernUi.Marker.HIDDEN to L.settings.modern.hidden
                        ), ModernUi::chooseMarker
                    )
                }
            }
        }
        if (section == AGENT_STEPS) part("steps", "switch", "settings.dialog.groupAgentSteps", "settings.dialog.foldAfterStepsInARow") {
            SettingsCardRow {
                SearchableSetting(SettingsSection.AGENT_STEPS, L.settings.dialog.groupAgentSteps,
                    hint = L.settings.dialog.runsOfThinkingAndToolCalls, keywords = "fold collapse tool calls pill", jarvis = "group_agent_steps") {
                    SettingsSwitch(L.settings.dialog.groupAgentSteps, groupAgentSteps, onToggleGroupAgentSteps)
                }
                if (groupAgentSteps) {
                    SettingsRule()
                    SearchableSetting(SettingsSection.AGENT_STEPS, L.settings.dialog.foldAfterStepsInARow,
                        keywords = "group agent minimum pill", jarvis = "group_steps_min") {
                        SettingsChoice(L.settings.dialog.foldAfterStepsInARow, groupStepsMin,
                            (0..6).map { it to when (it) { 0 -> L.settings.alpha.zero; 1 -> L.settings.alpha.single; else -> L.settings.alpha.folds(it) } }, onSetGroupStepsMin)
                    }
                }
            }
        }
        if (section == MESSAGE_DETAILS) part("stats", "switch", "settings.dialog.showMessageStats", "settings.dialog.showReplyCost") {
            SettingsCardRow {
                SearchableSetting(SettingsSection.MESSAGE_DETAILS, L.settings.dialog.showMessageStats,
                    hint = L.settings.dialog.tokenCountsCachePercentageAndTime, keywords = "tokens usage time", jarvis = "show_message_stats") {
                    SettingsSwitch(L.settings.dialog.showMessageStats, showMessageStats, onToggleShowMessageStats)
                }
                SettingsRule()
                SearchableSetting(SettingsSection.MESSAGE_DETAILS, L.settings.dialog.showReplyCost,
                    hint = L.settings.dialog.whatEachReplyCostWhenTheAgent, keywords = "price money dollars reply") {
                    SettingsSwitch(L.settings.dialog.showReplyCost, cost,
                        ReplyCostSetting::set, enabled = showMessageStats,
                        hint = if (showMessageStats) L.settings.dialog.whatEachReplyCostWhenTheAgent else L.settings.personal.cost)
                }
            }
        }
        if (section == CHAT_HEADER) part("header", "icons", "settings.dialog.chatHeaderIcons",
            "settings.dialog.newChat", "settings.dialog.ideCodeEditor", "common.terminal", "settings.dialog.webBrowser",
            "common.notesToDos", "settings.dialog.filesFileExplorer", "settings.dialog.runBuildRunCommands") {
            // Chat Header Icons Card: shortcut buttons in the chat's top bar, next to the project
            ChatHeaderIconsCard(
                items = chatHeaderItems,
                onSetItems = onSetChatHeaderItems
            )
        }
    }
}

@Composable
private fun LinkSettings() {
    val context = LocalContext.current
    val prefs = remember(context) { AuthPreferences(context) }
    val scope = rememberCoroutineScope()
    val mode by prefs.chatLinkOpenMode.collectAsState(initial = null)
    val choices = listOf("ASK" to L.settings.dialog.chatLinksAsk,
        "IN_APP" to L.settings.dialog.chatLinksInApp, "EXTERNAL" to L.settings.dialog.chatLinksExternal)
    val selected = mode?.uppercase()
    SettingsForm {
        part("domain", "sample") {
            SettingsPreview {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(L.settings.alpha.domain)
                    Icon(when (selected) {
                        "IN_APP" -> Icons.Outlined.Web
                        "EXTERNAL" -> Icons.Outlined.OpenInNew
                        else -> Icons.Outlined.HelpOutline
                    }, null)
                    Text(choices.find { it.first == selected }?.second ?: L.common.loading)
                }
            }
        }
        part("links", "choice", "settings.dialog.chatLinksOpenIn") {
            SearchableSetting(SettingsSection.CHAT_LINKS, L.settings.dialog.chatLinksOpenIn,
                hint = L.settings.dialog.chatLinksOpenInHint, keywords = "browser url localhost link default") {
                Column {
                    SettingsGroupLabel(L.settings.dialog.chatLinksOpenIn)
                    SettingsCardRow {
                        choices.forEachIndexed { index, (id, label) ->
                            if (index > 0) SettingsRule()
                            CheckedSetting(label, id == selected, enabled = selected != null) {
                                scope.launch { prefs.saveChatLinkOpenMode(id) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionSample(team: Boolean) {
    val marker = ModernUi.marker
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(if (team) L.settings.personal.sampleOther else L.settings.personal.sampleTitle)
            if (marker != ModernUi.Marker.HIDDEN) Text(if (team) L.settings.alpha.minutes(12)
                else L.settings.eta.sampleProject + " · " + L.settings.alpha.minutes(2),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (team) ai.antigem.ui.drawer.TeamMarker(marker, L.common.teams) { size ->
            ai.antigem.ui.teams.TeamsEmblemIcon(size)
        } else ai.antigem.ui.drawer.SessionMarker(marker, L.common.claude) { size, mono ->
            AgentLogo(AgentKind.CLAUDE, Modifier.size(size), monochrome = mono)
        }
    }
}

@Composable
private fun HeaderSample(items: List<String>, floating: Boolean, telemetry: Boolean) {
    val density = LocalDensity.current
    val insets = ai.antigem.ui.chat.chatDrawingInsets()
    val direction = LocalLayoutDirection.current
    val pixels = LocalWindowInfo.current.containerSize.width - insets.getLeft(density, direction) - insets.getRight(density, direction)
    val width = with(density) { pixels.toDp() } - GlassTopAppBarDefaults.HorizontalPadding * 2
    val center = with(density) { 112.sp.toDp().coerceAtLeast(112.dp) }
    val shortcuts = ai.antigem.ui.chat.eligibleHeaderItems(items, !floating, !floating, floating)
    val layout = ai.antigem.ui.chat.headerLayout(shortcuts, floating, telemetry, width, center, LocalTalkBackOn.current)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = (maxWidth / width.coerceAtLeast(1.dp)).coerceIn(.15f, 1f)
        val slot = Modifier.size(ChatActionSlot * scale)
        val icon = slot.padding((ChatActionSlot - ChatActionIcon) / 2 * scale)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Menu, L.chat.screen.openDrawer, icon)
            Column(Modifier.weight(1f)) {
                Text(L.settings.personal.sampleTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    AgentLogo(AgentKind.CLAUDE, Modifier.size(16.dp))
                    Text(L.settings.eta.sampleProject, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            layout.visible.forEach { id ->
                val glyph = if (id == "newchat") slot.padding((ChatActionSlot - NewChatIconSize) / 2 * scale) else icon
                Icon(headerShortcutIcon(id), shortcutLabel(id), glyph)
            }
        }
    }
    val legend = layout.hidden
    if (legend.isNotEmpty()) Text(L.settings.alpha.overflow + " · " + legend.joinToString { shortcutLabel(it) },
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun LayoutKey(section: SettingsSection, items: List<String>, floating: Boolean, telemetry: Boolean,
    handle: String, pages: List<String>, orientation: String) {
    val edge = rememberFloatingSwitcherStyle() == "RIGHT_EDGE"
    val network by ai.antigem.data.netcap.NetcapFeature.active.collectAsState()
    SettingsPreview(label = if (section == FLOATING_PILLS) L.settings.personal.pillSetup else L.settings.alpha.layout) {
        if (section == CHAT_NAVIGATION) {
            HeaderSample(items, floating, telemetry)
            SettingsRule(0.dp)
            SessionSample(false)
            JumpDiagram(1f, handle, edge)
        } else PillExample(section, handle, pages.filter { it != "network" || network }, edge, orientation)
    }
}
