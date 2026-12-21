package ai.antigem.ui.settings

import ai.antigem.i18n.L
import ai.antigem.theme.ChatWallpaper
import ai.antigem.theme.LocalChatScheme
import ai.antigem.theme.LocalUiSurfaceConfig
import ai.antigem.theme.chatWallpaper
import ai.antigem.theme.chatWallpaperMinimumFade
import ai.antigem.theme.themeCardWallpaper
import ai.antigem.ui.components.capturePage
import ai.antigem.ui.components.rememberFilePickerLauncher
import ai.antigem.ui.components.rememberPane
import ai.antigem.ui.components.uiGlassPanel
import ai.antigem.ui.settings.components.*
import ai.antigem.ui.settings.search.SearchableSetting
import ai.antigem.ui.settings.search.searchDependency
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
internal fun ChatWallpaperPage() {
    val context = LocalContext.current.applicationContext
    val pick = rememberFilePickerLauncher(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) ChatWallpaper.setPicture(uri) {
            Toast.makeText(context, L.settings.chatWallpaper.couldNotOpen, Toast.LENGTH_SHORT).show()
        }
    }
    val selection = ChatWallpaper.selection
    val picture = selection == ChatWallpaper.PICTURE
    val saving = ChatWallpaper.saving
    val dark = LocalChatScheme.current.theme.dark
    val name = when (selection) {
        ChatWallpaper.AUTOMATIC -> L.settings.chatWallpaper.automatic
        ChatWallpaper.PICTURE -> L.settings.chatWallpaper.picture
        else -> ChatWallpaper.scene(dark)?.name ?: L.settings.chatWallpaper.none
    }
    var choosing by remember(LocalSettingsPresented.current) { mutableStateOf(false) }
    val saved = if (picture) ChatWallpaper.fade else ChatWallpaper.artFade
    var fade by remember(selection, saved) { mutableFloatStateOf(saved) }
    val minimum = chatWallpaperMinimumFade()
    searchDependency(selection == ChatWallpaper.NONE, "settings.chatWallpaper.background",
        L.settings.chatWallpaper.background) { it == "settings.chatWallpaper.fade" }
    searchDependency(!picture, "settings.chatWallpaper.choosePicture",
        L.settings.chatWallpaper.choosePicture) { it == "settings.chatWallpaper.soften" }

    SettingsForm {
        part("wallpaper", "choice", "settings.alpha.preview", "settings.chatWallpaper.background",
            "settings.chatWallpaper.choosePicture") {
            SettingsCardRow {
                SearchableSetting(SettingsSection.CHAT_WALLPAPER, L.settings.alpha.preview, keywords = "wallpaper glass") {
                    Column {
                        SettingsGroupLabel(L.settings.alpha.preview)
                        WallpaperPreview(name, fade)
                    }
                }
                SearchableSetting(SettingsSection.CHAT_WALLPAPER, L.settings.chatWallpaper.background,
                    keywords = "wallpaper automatic built-in scenes none remove") {
                    Row(Modifier.fillMaxWidth().settingsFocusRing()
                        .clickable(enabled = !saving, role = Role.Button) { choosing = true }
                        .heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(L.settings.chatWallpaper.background, Modifier.weight(1f).padding(end = 8.dp),
                            style = MaterialTheme.typography.titleMedium)
                        Text(name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Icon(Icons.Default.KeyboardArrowDown, null, Modifier.size(18.dp))
                    }
                }
                SettingsRule()
                SearchableSetting(SettingsSection.CHAT_WALLPAPER, L.settings.chatWallpaper.choosePicture,
                    keywords = "wallpaper change image photo gallery") {
                    TextButton(
                        onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        enabled = !saving, modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (saving) L.common.loading else L.settings.chatWallpaper.choosePicture)
                    }
                }
            }
        }
        if (selection != ChatWallpaper.NONE) part("adjust", "slider", "settings.chatWallpaper.fade",
            "settings.chatWallpaper.soften") {
            SettingsCardRow {
                SearchableSetting(SettingsSection.CHAT_WALLPAPER, L.settings.chatWallpaper.fade,
                    keywords = "wallpaper dim opacity brightness contrast") {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        SettingsSlider(L.settings.chatWallpaper.fade, fade, 0f..0.95f, 18,
                            { L.settings.shell.percent((it * 100).roundToInt()) }, { fade = it },
                            onFinished = { ChatWallpaper.changeFade(fade) }, adjustment = .05f, numericButtons = true)
                        if (minimum > fade + .001f) Text(
                            L.settings.chatWallpaper.atLeastValueHere((minimum * 100).roundToInt()),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (picture) {
                    SettingsRule()
                    SearchableSetting(SettingsSection.CHAT_WALLPAPER, L.settings.chatWallpaper.soften,
                        hint = L.settings.chatWallpaper.softenHint, keywords = "wallpaper photo blur") {
                        SettingsSwitch(L.settings.chatWallpaper.soften, ChatWallpaper.soften,
                            ChatWallpaper::changeSoften, enabled = !saving)
                    }
                }
            }
        }
    }
    if (choosing && !saving) SettingsSheet({ choosing = false }) {
        fun choose(id: String) {
            ChatWallpaper.select(id)
            choosing = false
        }
        SettingsGroupLabel(L.settings.chatWallpaper.background)
        LazyColumn(Modifier.fillMaxWidth().selectableGroup()) {
            item {
                CheckedSetting(L.settings.chatWallpaper.none, selection == ChatWallpaper.NONE) { choose(ChatWallpaper.NONE) }
                CheckedSetting(L.settings.chatWallpaper.automatic, selection == ChatWallpaper.AUTOMATIC) {
                    choose(ChatWallpaper.AUTOMATIC)
                }
                if (ChatWallpaper.hasPicture) {
                    CheckedSetting(L.settings.chatWallpaper.picture, picture) { choose(ChatWallpaper.PICTURE) }
                }
            }
            items(ChatWallpaper.scenes.sortedBy { it.dark != dark }, key = { it.id }) { scene ->
                VisualChoice(scene.name, selection == scene.id, { choose(scene.id) }) {
                    Spacer(Modifier.fillMaxWidth().height(94.dp).clip(RoundedCornerShape(12.dp)).themeCardWallpaper(scene))
                }
            }
        }
    }
}

/** Sample only this bounded wallpaper layer, never the real conversation or the Settings list. */
@Composable
private fun WallpaperPreview(name: String, fade: Float) {
    val colors = LocalChatScheme.current.material
    val page = if (LocalSettingsPresented.current && LocalUiSurfaceConfig.current.live)
        rememberPane(colors.surface) else null
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(174.dp)
        .clip(RoundedCornerShape(12.dp)).clearAndSetSemantics { contentDescription = name }) {
        Spacer(Modifier.matchParentSize().capturePage(page).chatWallpaper(previewFade = fade))
        Text(L.settings.eta.empty, Modifier.align(Alignment.Center).padding(horizontal = 16.dp),
            style = MaterialTheme.typography.titleMedium, color = colors.onSurface, maxLines = 1)
        val shape = RoundedCornerShape(24.dp)
        val panel = if (page == null) Modifier.background(colors.surfaceContainerHigh, shape)
            else Modifier.uiGlassPanel(page, shape)
        Box(Modifier.align(Alignment.BottomCenter).padding(12.dp).fillMaxWidth().height(44.dp).then(panel),
            contentAlignment = Alignment.CenterStart) {
            Text(L.settings.glass.specimen, Modifier.padding(horizontal = 16.dp),
                color = colors.onSurface, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
        }
    }
}
