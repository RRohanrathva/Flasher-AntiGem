package ai.antigem.ui.settings.chat

import ai.antigem.data.preferences.AuthPreferences
import ai.antigem.data.preferences.SwitcherAppearance
import ai.antigem.data.preferences.EdgeExpansion
import ai.antigem.ui.components.EdgeGrip
import ai.antigem.ui.components.EdgeDock
import ai.antigem.ui.components.FloatingSwitcherItemButton
import ai.antigem.i18n.L
import ai.antigem.ui.components.floatingSwitcherHandleIcon
import ai.antigem.ui.settings.*
import ai.antigem.ui.settings.SettingsSection.*
import ai.antigem.ui.settings.components.*
import ai.antigem.ui.settings.home.DirectoryLinks
import ai.antigem.ui.settings.search.SearchableSetting
import ai.antigem.ui.settings.search.searchTarget
import ai.antigem.ui.settings.search.searchableSetting
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@Composable
internal fun FloatingPillsSubScreen(
    floatingSwitcherOrientation: String,
    floatingSwitcherItems: List<String>,
    floatingSwitcherAutoCollapseSec: Int,
    floatingSwitcherHandleIcon: String,
    section: SettingsSection,
    open: (SettingsSection) -> Unit,
    onSetFloatingSwitcherOrientation: (String) -> Unit,
    onSetFloatingSwitcherHandleIcon: (String) -> Unit,
    onSetFloatingSwitcherItems: (List<String>) -> Unit,
    onSetFloatingSwitcherAutoCollapseSec: (Int) -> Unit,
    onResetFloatingSwitcherPosition: () -> Unit
) {
    val iconPanelInUse = rememberPageOverviewMode() != "SWITCHER"
    val isEdgeHandle = rememberFloatingSwitcherStyle().equals("RIGHT_EDGE", ignoreCase = true)

    val netcapOn by ai.antigem.data.netcap.NetcapFeature.active.collectAsState()
    ai.antigem.ui.settings.search.searchDependency(section == PILL_PAGES && !netcapOn,
        "settings.dialog.customizeIconsOrder", L.settings.dialog.customizeIconsOrder) { it == "netcap.ui.switcherLabel" }
    val visible = floatingSwitcherItems.filter { it != "network" || netcapOn }
    var resetCount by remember { mutableIntStateOf(0) }
    var draft by remember(section) { mutableStateOf<Float?>(null) }
    var styleDraft by remember(section, isEdgeHandle) { mutableStateOf<SwitcherAppearance?>(null) }
    Column(Modifier.fillMaxSize().settingsScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(SettingsGap)) {
        if (section != PILL_POSITION && section != PILL_HANDLE) SettingsPreview {
            PillExample(section, floatingSwitcherHandleIcon, visible, isEdgeHandle, floatingSwitcherOrientation, draft)
        }
        when (section) {
            PILL_HANDLE -> {
                val saved = rememberSwitcherAppearance()
                val style = styleDraft ?: saved
                SwitcherStyleAndSizeOptions(floatingSwitcherHandleIcon, isEdgeHandle, iconPanelInUse, style, { styleDraft = it }) {
                    SettingsPreview {
                        PillExample(section, floatingSwitcherHandleIcon, visible, isEdgeHandle,
                            floatingSwitcherOrientation, appearance = style)
                    }
                }
                if (!isEdgeHandle) SettingsCardRow {
                    SearchableSetting(SettingsSection.PILL_HANDLE, L.settings.dialog.collapsedIcon,
                        hint = L.settings.dialog.theIconOnTheSmallHandle, keywords = "switcher handle pill symbol") {
                        Column {
                            SettingsGroupLabel(L.settings.dialog.collapsedIcon)
                            SymbolPicker(floatingSwitcherHandleIcon, onSetFloatingSwitcherHandleIcon)
                        }
                    }
                }
                if (iconPanelInUse) SettingsCardRow {
                    SearchableSetting(SettingsSection.PILL_HANDLE, L.settings.dialog.layoutOrientation,
                        keywords = "switcher vertical horizontal direction") {
                        SettingsChoice(L.settings.dialog.layoutOrientation, floatingSwitcherOrientation.uppercase(),
                            listOf("VERTICAL" to L.settings.dialog.vertical, "HORIZONTAL" to L.settings.dialog.horizontal),
                            onSetFloatingSwitcherOrientation)
                    }
                    SettingsRule()
                    SearchableSetting(SettingsSection.PILL_HANDLE, L.settings.dialog.autoCollapseTimeout,
                        hint = L.settings.dialog.automaticallyCollapsesIntoASmallHandle, keywords = "timeout never") {
                        SettingsChoice(L.settings.dialog.autoCollapseTimeout, floatingSwitcherAutoCollapseSec,
                            listOf(0, 3, 5, 10, 15).map {
                                it to if (it == 0) L.common.never else L.settings.chrootSettingsScreens.ageSeconds(it)
                            }, onSetFloatingSwitcherAutoCollapseSec)
                    }
                } else {
                    SettingsCardRow {
                        Text(L.settings.personal.panel, Modifier.searchTarget(SettingsSection.PILL_HANDLE,
                            L.settings.dialog.pillGroupOverview).padding(16.dp))
                    }
                    DirectoryLinks(PILL_OVERVIEW to ai.antigem.ui.settings.home.SettingsHomeIcons.Home, open = open)
                    ai.antigem.ui.settings.search.searchDependency(true, "settings.dialog.pillGroupOverview",
                        L.settings.dialog.pillGroupOverview) {
                        it == "settings.dialog.layoutOrientation" || it == "settings.dialog.autoCollapseTimeout" ||
                            it == "settings.switcherOverviewSettings.iconSize" ||
                            (isEdgeHandle && (it == "settings.switcherOverviewSettings.expansionLayout" ||
                                it == "settings.switcherOverviewSettings.tryHandle"))
                    }
                }
            }
            PILL_OVERVIEW -> SwitcherPageOverviewOptions(draft) { draft = it }
            PILL_POSITION -> {
                key(resetCount) { PositionTrial(floatingSwitcherHandleIcon, isEdgeHandle, resetCount > 0) }
                SwitcherBehaviorAndLockOptions()
                SettingsCardRow {
                    TextButton({
                        resetCount++
                        onResetFloatingSwitcherPosition()
                    }, Modifier.searchableSetting(SettingsSection.PILL_POSITION,
                        L.settings.dialog.resetScreenPositionToRightCenter, keywords = "switcher pill move back").fillMaxWidth()) {
                        Text(L.settings.dialog.resetScreenPositionToRightCenter)
                    }
                }
            }
            PILL_PAGES -> {
                Column(Modifier.searchableSetting(SettingsSection.PILL_PAGES, L.settings.dialog.customizeIconsOrder,
                    keywords = "switcher reorder hide pages items")) {
                    SettingsGroupLabel(L.settings.dialog.customizeIconsOrder)
                    // Network only while the Network Interceptor is on (Settings → Network Interceptor)
                    val allAvailable = listOf("chat", "ide", "terminal", "browser", "notes", "files", "run", "private", "teams", "network")
                        .filter { it != "network" || netcapOn }
                    fun save(updated: List<String>) {
                        val next = updated.toMutableList()
                        // An unavailable page retains its saved slot while the rest are edited.
                        if (!netcapOn && "network" in floatingSwitcherItems) {
                            next.add(floatingSwitcherItems.indexOf("network").coerceAtMost(next.size), "network")
                        }
                        onSetFloatingSwitcherItems(next)
                    }
                    OrderGroups(visible, allAvailable, true, ::save) { itemId ->
                        val itemLabel = pillPageTitle(itemId)
                        val target = when (itemId) {
                            "chat" -> Modifier.searchableSetting(SettingsSection.PILL_PAGES, L.common.chat)
                            "ide" -> Modifier.searchableSetting(SettingsSection.PILL_PAGES, L.settings.dialog.ideCodeEditor)
                            "terminal" -> Modifier.searchableSetting(SettingsSection.PILL_PAGES, L.common.terminal)
                            "browser" -> Modifier.searchableSetting(SettingsSection.PILL_PAGES, L.settings.dialog.webBrowser)
                            "notes" -> Modifier.searchableSetting(SettingsSection.PILL_PAGES, L.common.notesToDos)
                            "files" -> Modifier.searchableSetting(SettingsSection.PILL_PAGES, L.settings.dialog.filesFileExplorer)
                            "run" -> Modifier.searchableSetting(SettingsSection.PILL_PAGES, L.settings.dialog.runBuildRunCommands)
                            "private" -> Modifier.searchableSetting(SettingsSection.PILL_PAGES, L.privateSpace.settings.switcherLabel)
                            "network" -> Modifier.searchableSetting(SettingsSection.PILL_PAGES, L.netcap.ui.switcherLabel)
                            "teams" -> Modifier.searchableSetting(SettingsSection.PILL_PAGES, L.common.teams)
                            else -> Modifier
                        }
                        OrderItem(itemLabel, pillPageIcon(itemId), target)
                    }
                }
            }
            else -> Unit
        }
    }
}

private fun pillPageTitle(itemId: String) = when (itemId) {
    "chat" -> L.common.chat
    "ide" -> L.settings.dialog.ideCodeEditor
    "terminal" -> L.common.terminal
    "browser" -> L.settings.dialog.webBrowser
    "notes" -> L.common.notesToDos
    "files" -> L.settings.dialog.filesFileExplorer
    "run" -> L.settings.dialog.runBuildRunCommands
    "private" -> L.privateSpace.settings.switcherLabel
    "network" -> L.netcap.ui.switcherLabel
    "teams" -> L.common.teams
    else -> itemId
}

internal fun pillPageIcon(itemId: String) = when (itemId) {
    "chat" -> Icons.Outlined.ChatBubbleOutline
    "ide" -> Icons.Outlined.Code
    "terminal" -> Icons.Outlined.Terminal
    "browser" -> Icons.Outlined.Language
    "notes" -> Icons.Outlined.EditNote
    "files" -> Icons.Outlined.FolderOpen
    "run" -> Icons.Outlined.PlayCircle
    "private" -> Icons.Outlined.Shield
    "network" -> Icons.Outlined.SwapVert
    "teams" -> Icons.Outlined.Groups
    else -> Icons.Outlined.ChatBubbleOutline
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SymbolPicker(id: String, change: (String) -> Unit) {
    val names = listOf(L.settings.alpha.spark, L.settings.alpha.grid, L.settings.alpha.apps,
        L.settings.alpha.dashboard, L.settings.alpha.widgets, L.settings.alpha.layers,
        L.settings.alpha.hub, L.settings.alpha.drag, L.settings.alpha.arrow)
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.Center) {
        ai.antigem.ui.components.FloatingSwitcherHandleIcons.forEachIndexed { i, (key, icon) ->
            val selected = id == key
            Box(Modifier.size(54.dp).settingsFocusRing().selectable(selected, role = Role.RadioButton) { change(key) },
                contentAlignment = Alignment.Center) {
                Icon(icon, names[i], Modifier.size(24.dp), tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                if (selected) Icon(Icons.Outlined.Check, null, Modifier.size(15.dp).align(Alignment.BottomEnd), tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun pillPrefs(): AuthPreferences {
    val context = LocalContext.current
    return remember(context) { AuthPreferences(context) }
}

@Composable
internal fun PillExample(section: SettingsSection, handle: String, pages: List<String>, edge: Boolean,
    orientation: String, draft: Float? = null, appearance: SwitcherAppearance = rememberSwitcherAppearance()) {
    val prefs = pillPrefs()
    val mode = rememberPageOverviewMode()
    val layout by prefs.pageOverviewLayout.collectAsState(initial = prefs.getPageOverviewLayoutSync())
    val own by prefs.overviewPillScale.collectAsState(initial = prefs.getOverviewPillScaleSync())
    val overview = section != PILL_PAGES && (mode == "SWITCHER" || section == PILL_OVERVIEW && mode == "OWN_PILL")
    val separate = section == PILL_OVERVIEW && mode == "OWN_PILL"
    if (edge && !overview && section != PILL_PAGES) {
        EdgeExample(appearance, pages, orientation.equals("VERTICAL", true), section == PILL_HANDLE)
        return
    }
    val description = listOf(
        if (separate) L.settings.switcherOverviewSettings.itsOwnPill else if (edge)
            L.settings.switcherOverviewSettings.pillStyleRightEdge else L.settings.switcherOverviewSettings.pillStyleFloating,
        if (overview) L.settings.dialog.pillGroupOverview else if (orientation.equals("VERTICAL", true))
            L.settings.dialog.vertical else L.settings.dialog.horizontal,
        pages.joinToString { pillPageTitle(it) }
    ).joinToString(" · ")
    Row(Modifier.fillMaxWidth().heightIn(min = 120.dp).clearAndSetSemantics { contentDescription = description }, horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (section != PILL_PAGES) {
            Handle(handle, edge && !separate, if (separate) draft ?: own else appearance.pillScale,
                Modifier, own = separate, appearance = appearance)
            Icon(Icons.Outlined.ChevronRight, null)
        }
        if (overview) Column(Modifier.weight(1f)) {
            OverviewThumbnail(layout)
            Text(L.settings.dialog.pillGroupOverview, style = MaterialTheme.typography.labelSmall)
        } else BoxWithConstraints(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            val vertical = orientation.equals("VERTICAL", true)
            val size = 24.dp * appearance.iconScale
            val capacity = ((if (vertical) 120.dp else maxWidth) / size).toInt().coerceAtLeast(1)
            val shown = if (pages.size > capacity) capacity - 1 else pages.size
            val symbols: @Composable () -> Unit = {
                pages.take(shown).forEach { Icon(pillPageIcon(it), null, Modifier.size(size).padding(2.dp)) }
                if (shown < pages.size) Text("+" + (pages.size - shown), style = MaterialTheme.typography.labelSmall)
            }
            if (vertical) Column { symbols() } else Row(verticalAlignment = Alignment.CenterVertically) { symbols() }
        }
    }
}

@Composable
private fun Handle(id: String, edge: Boolean, scale: Float, modifier: Modifier, locked: Boolean = false,
    own: Boolean = false, appearance: SwitcherAppearance) {
    if (edge) {
        EdgeGrip(appearance, modifier.alpha(appearance.idleOpacity).semantics {
            contentDescription = appearance.design.label()
        }, locked = locked)
        return
    }
    Box(modifier.size(44.dp * scale).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(50)),
        contentAlignment = Alignment.Center) {
        Icon(when {
            locked -> Icons.Outlined.Lock
            own -> Icons.Outlined.Dashboard
            else -> floatingSwitcherHandleIcon(id)
        }, if (own) L.settings.switcherOverviewSettings.itsOwnPill else L.settings.dialog.navigationPills,
            Modifier.size(22.dp * scale), tint = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

@Composable
internal fun BoxScope.SavedHandle(handle: String, edge: Boolean) {
    val prefs = pillPrefs()
    val (x, y) = remember(prefs) { prefs.getFloatingSwitcherPositionSync() }
    val appearance = rememberSwitcherAppearance()
    Handle(handle, edge, .65f * appearance.pillScale,
        Modifier.align(AbsoluteAlignment.TopLeft).layoutSpot(if (edge) 1f else x, y),
        appearance = appearance.copy(edgeScale = .65f * appearance.edgeScale))
}

private fun Modifier.layoutSpot(x: Float, y: Float) = this.layout { measurable, constraints ->
    val child = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    layout(constraints.maxWidth, constraints.maxHeight) {
        child.place(((constraints.maxWidth - child.width) * x.coerceIn(0f,1f)).roundToInt(),
            ((constraints.maxHeight - child.height) * y.coerceIn(0f,1f)).roundToInt())
    }
}

@Composable
private fun PositionTrial(handle: String, edge: Boolean, reset: Boolean) {
    val prefs = pillPrefs()
    val locked by prefs.floatingSwitcherLocked.collectAsState(initial = prefs.getFloatingSwitcherLockedSync())
    val above by prefs.floatingSwitcherKeepAboveInput.collectAsState(initial = prefs.getFloatingSwitcherKeepAboveInputSync())
    val appearance = rememberSwitcherAppearance()
    val initial = remember { if (reset) 1f to .5f else prefs.getFloatingSwitcherPositionSync() }
    var x by remember { mutableFloatStateOf(if (edge) 1f else initial.first) }
    var y by remember { mutableFloatStateOf(initial.second) }
    fun move(dx: Float, dy: Float) {
        if (locked) return
        if (!edge) x = (x + dx).coerceIn(0f, 1f)
        y = (y + dy).coerceIn(0f, 1f)
    }
    SettingsCardRow {
        SettingsGroupLabel(L.settings.alpha.trial)
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(144.dp)) {
            Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(24.dp)
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(12.dp)))
            BoxWithConstraints(Modifier.fillMaxSize().padding(bottom = if (above) 24.dp else 0.dp)) {
                val w = constraints.maxWidth
                val h = constraints.maxHeight
                val drag = if (locked) Modifier else Modifier.pointerInput(w, h, edge) {
                    detectDragGestures { change, delta ->
                        change.consume()
                        move(delta.x / (w - size.width).coerceAtLeast(1), delta.y / (h - size.height).coerceAtLeast(1))
                    }
                }
                val position = L.settings.shell.percent((x * 100).roundToInt()) + " · " + L.settings.shell.percent((y * 100).roundToInt())
                Handle(handle, edge, appearance.pillScale,
                    Modifier.layoutSpot(x,y).semantics { stateDescription = position }.then(drag), locked,
                    appearance = appearance)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            if (!edge) IconButton({ move(-.1f,0f) }, enabled = !locked) { Icon(Icons.Outlined.ArrowBack, L.settings.alpha.left) }
            IconButton({ move(0f,-.1f) }, enabled = !locked) { Icon(Icons.Outlined.ArrowUpward, L.settings.dialog.moveUp) }
            IconButton({ move(0f,.1f) }, enabled = !locked) { Icon(Icons.Outlined.ArrowDownward, L.settings.dialog.moveDown) }
            if (!edge) IconButton({ move(.1f,0f) }, enabled = !locked) { Icon(Icons.Outlined.ArrowForward, L.settings.alpha.right) }
        }
    }
}

/** Keep the idle sample visible while trying the dock. Taps change only local state. */
@Composable
private fun EdgeExample(appearance: SwitcherAppearance, pages: List<String>, vertical: Boolean, interactive: Boolean) {
    var open by remember(appearance.expansion, vertical, appearance.iconScale) { mutableStateOf(true) }
    var selectedPage by remember(pages) { mutableStateOf(pages.firstOrNull()) }
    val expanded = open || !interactive
    val action = if (expanded) L.components.floatingSwitcherWidget.collapseSwitcher
        else L.components.floatingSwitcherWidget.expandSwitcher
    val description = listOf(appearance.design.label(), L.settings.shell.percent((appearance.idleOpacity * 100).roundToInt()),
        appearance.expansion.label(), if (vertical) L.settings.dialog.vertical else L.settings.dialog.horizontal,
        pages.joinToString { pillPageTitle(it) }).joinToString(" · ")
    val scene = Modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surface)
    val density = LocalDensity.current
    Row(Modifier.fillMaxWidth().height(152.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        val tryHandle = if (!interactive) Modifier else Modifier.searchableSetting(SettingsSection.PILL_HANDLE,
            L.settings.switcherOverviewSettings.tryHandle, keywords = "sidepill preview expand collapse")
            .settingsFocusRing().clickable(role = Role.Button, onClickLabel = action) { open = !open }
        Column(Modifier.weight(.36f).fillMaxHeight().then(scene).then(tryHandle)
            .semantics { contentDescription = description }, horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = AbsoluteAlignment.CenterRight) {
                EdgeGrip(appearance, Modifier.alpha(appearance.idleOpacity))
            }
            if (interactive) Text(L.settings.switcherOverviewSettings.tryHandle, Modifier.padding(6.dp),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        val semantics = if (interactive) Modifier else Modifier.clearAndSetSemantics {}
        BoxWithConstraints(Modifier.weight(.64f).fillMaxHeight().then(scene).then(semantics),
            contentAlignment = AbsoluteAlignment.CenterRight) {
            if (!expanded) {
                EdgeGrip(appearance, Modifier.clickable(role = Role.Button, onClickLabel = action) { open = true }
                    .semantics { contentDescription = action }.alpha(appearance.idleOpacity))
            } else {
                val endButton = appearance.expansion == EdgeExpansion.DETACHED || appearance.expansion == EdgeExpansion.INLINE
                val side = when (appearance.expansion) {
                    EdgeExpansion.ANCHORED -> maxOf(32f, 24f * appearance.edgeScale + 8f)
                    EdgeExpansion.UNIFIED -> 24f * appearance.iconScale
                    EdgeExpansion.DETACHED -> 14f
                    EdgeExpansion.INLINE -> 0f
                }
                // Reserve room for at least one real icon and the overflow count.
                val minimumWidth = if (vertical) 44f else if (endButton) 132f else 92f
                val zoom = minOf(.78f, maxWidth.value / (side + minimumWidth * appearance.iconScale))
                    .coerceAtLeast(.1f)
                val available = if (vertical) maxHeight.value / zoom else maxWidth.value / zoom - side
                val capacity = (((available / appearance.iconScale - 10f) / 40f).toInt() -
                    if (endButton) 1 else 0).coerceAtLeast(1)
                val count = if (pages.size > capacity) capacity - 1 else pages.size
                val closePreview: (() -> Unit)? = if (interactive) { { open = false } } else null
                CompositionLocalProvider(LocalDensity provides Density(density.density * zoom, density.fontScale)) {
                    EdgeDock(appearance, vertical, onClose = closePreview) {
                        pages.take(count).forEach { id ->
                            if (interactive) FloatingSwitcherItemButton(
                                icon = pillPageIcon(id), contentDescription = pillPageTitle(id),
                                isSelected = id == selectedPage, onClick = { selectedPage = id }
                            ) else Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                                Icon(pillPageIcon(id), null, Modifier.size(20.dp))
                            }
                        }
                        if (count < pages.size) Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                            Text("+" + (pages.size - count), fontSize = 13.sp, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
