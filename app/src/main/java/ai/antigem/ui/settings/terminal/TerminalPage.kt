package ai.antigem.ui.settings.terminal

import ai.antigem.data.preferences.AuthPreferences
import ai.antigem.i18n.L
import ai.antigem.ui.settings.*
import ai.antigem.ui.settings.SettingsSection.*
import ai.antigem.ui.settings.components.*
import ai.antigem.ui.settings.connections.ConnectionCard
import ai.antigem.ui.settings.connections.ConnectionColumn
import ai.antigem.ui.settings.home.DirectoryLinks
import ai.antigem.ui.settings.search.SearchableSetting
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CoroutineScope
import ai.antigem.ui.settings.connections.runtimeName
import ai.antigem.ui.settings.search.searchDependency
import ai.antigem.data.local.chroot.ChrootManager
import androidx.compose.ui.text.font.FontWeight

/** Owned by the window's RuntimeEditors, indexed by Settings visit. No credentials or
 * pasted properties are serialized with the route or the scroll position. */
internal class TerminalDraft {
    var ssh by mutableStateOf<SshDraft?>(null)
    var keys by mutableStateOf<KeyDraft?>(null)
    val dirty get() = ssh?.dirty == true || keys?.dirty == true
    val saving get() = ssh?.saving == true || keys?.saving == true
    fun discard() {
        ssh?.reset()
        keys?.resetDraft()
    }
}

@Composable
internal fun TerminalPage(
    page: SettingsSection, editor: TerminalDraft, prefs: AuthPreferences,
    writes: CoroutineScope, toggle: (Boolean) -> Unit, open: (SettingsSection) -> Unit, launch: () -> Unit
) {
    ConnectionColumn {
        when (page) {
            TERMINAL -> {
                ShellPreview(prefs)
                ConnectionCard {
                    TabDestination(prefs)
                    SearchableSetting(SettingsSection.TERMINAL, L.settings.dialog.launchTerminalNow, keywords = "open terminal now shell") {
                        Button(launch, Modifier.fillMaxWidth()) { Text(L.settings.dialog.launchTerminalNow) }
                    }
                }
                TermuxUpdateAction(prefs)
                DirectoryLinks(
                    TERMINAL_CONNECTION to Icons.Outlined.Dns,
                    TERMINAL_TEXT to Icons.Outlined.TextFields,
                    TERMINAL_SESSIONS to Icons.Outlined.History,
                    TERMINAL_KEYBOARD to Icons.Outlined.Keyboard,
                    TERMINAL_GESTURES to Icons.Outlined.Swipe,
                    TERMINAL_LINUX to Icons.Outlined.DesktopWindows, open = open
                )
            }
            TERMINAL_CONNECTION -> TerminalConnection(editor, prefs, writes, toggle, open)
            TERMINAL_TEXT -> TextAndCursor(prefs, writes, open)
            TERMINAL_SESSIONS -> SessionPreferences(prefs, writes)
            TERMINAL_KEYBOARD -> KeyboardPreferences(prefs, writes, open)
            TERMINAL_KEYS -> ExtraKeysEditor(editor, prefs, writes)
            TERMINAL_GESTURES -> GesturePreferences(prefs, writes, open)
            else -> Unit
        }
    }
}

@Composable
private fun TabDestination(prefs: AuthPreferences) {
    val useSsh by prefs.useSshTerminal.collectAsState(initial = null)
    val host by prefs.termuxSshHost.collectAsState(initial = null)
    val port by prefs.termuxSshPort.collectAsState(initial = null)
    val user by prefs.termuxSshUser.collectAsState(initial = null)
    ChrootManager.activePath.collectAsState().value
    val location = when {
        useSsh == null -> L.common.loading
        AuthPreferences.remoteShell || (AuthPreferences.pcOverride == null && useSsh == true) ->
            if (host == null || user == null || port == null) L.common.loading
            else L.settings.terminal.ssh(user, host, port)
        ChrootManager.isActiveNow() -> L.settings.connections.local(ChrootManager.activeInstallNow()?.name ?: L.common.ubuntuChroot)
        else -> L.settings.connections.local(L.settings.shell.antigem)
    }
    Text(L.settings.terminal.tabs(location), fontWeight = FontWeight.Medium)
}

@Composable
private fun TerminalConnection(editor: TerminalDraft, prefs: AuthPreferences, writes: CoroutineScope,
                               toggle: (Boolean) -> Unit, open: (SettingsSection) -> Unit) {
    val remote = AuthPreferences.remoteShell
    val managed = remote || AuthPreferences.pcOverride != null
    val enabled = prefs.useSshTerminal.collectAsState(initial = null).value
    ConnectionCard {
        Text(L.settings.shell.address(L.settings.connections.running, runtimeName()))
        TabDestination(prefs)
        Hint(when {
            remote -> L.settings.terminal.overrideSsh
            managed -> L.settings.terminal.pcLocal
            else -> L.settings.dialog.terminalTabsOpenAShellWhere
        })
    }
    DirectoryLinks(SERVERS to Icons.Outlined.Dns, open = open)
    if (enabled == null) return
    searchDependency(!enabled || managed, "settings.dialog.useTerminalViaSsh", L.settings.dialog.useTerminalViaSsh) {
        it in setOf("settings.connections.host", "settings.dialog.sshHost", "common.port", "common.user", "settings.dialog.password",
            "settings.dialog.testSshConnection", "settings.dialog.saveSshSettings")
    }
    SettingsCardRow {
        SearchableSetting(SettingsSection.TERMINAL_CONNECTION, L.settings.dialog.useTerminalViaSsh, keywords = "remote shell termux sshd") {
            SettingsSwitch(L.settings.dialog.useTerminalViaSsh, if (managed) remote else enabled,
                toggle, !managed && !editor.saving, if (!managed && enabled) L.settings.dialog.directSshToTermuxSshdWithout else null)
        }
    }
    if (!managed && enabled) SshFields(editor, prefs, writes)
}

@Composable
internal fun LinuxIntegrations(chroot: Boolean, open: (SettingsSection) -> Unit) {
    ConnectionColumn {
        if (AuthPreferences.currentRemoteMode) ConnectionCard { Hint(L.settings.terminal.localTools) }
        if (chroot) DirectoryLinks(X11_DESKTOP to Icons.Outlined.DesktopWindows, open = open)
        else DirectoryLinks(TERMUX_SUPPORT to Icons.Outlined.Api, X11_DESKTOP to Icons.Outlined.DesktopWindows, open = open)
        DirectoryLinks(ADB_CONNECT to Icons.Outlined.PhonelinkSetup, SERVERS to Icons.Outlined.Dns, open = open)
    }
}
