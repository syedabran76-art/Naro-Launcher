package com.narostudios.launcher.ui.accounts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.narostudios.launcher.AppContainer
import com.narostudios.launcher.BuildConfig
import com.narostudios.launcher.data.db.AccountEntity
import com.narostudios.launcher.launcher.accounts.DeviceCode
import com.narostudios.launcher.ui.components.Banner
import com.narostudios.launcher.ui.components.BannerTone
import com.narostudios.launcher.ui.components.ButtonKind
import com.narostudios.launcher.ui.components.Mono
import com.narostudios.launcher.ui.components.NaroButton
import com.narostudios.launcher.ui.components.Panel
import com.narostudios.launcher.ui.components.ScreenHeader
import com.narostudios.launcher.ui.components.SectionLabel
import com.narostudios.launcher.ui.components.Tag
import com.narostudios.launcher.ui.naroViewModel
import com.narostudios.launcher.ui.theme.LocalNaroColors
import com.narostudios.launcher.ui.userMessage
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface MsAuthUi {
    data object Idle : MsAuthUi
    data class Pending(val code: DeviceCode) : MsAuthUi
    data object Working : MsAuthUi
    data class Error(val message: String) : MsAuthUi
}

class AccountsViewModel(private val c: AppContainer) : ViewModel() {
    val accounts = c.accounts.accounts.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val selected = c.settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), com.narostudios.launcher.data.settings.AppSettings())
    val notice = MutableStateFlow<Pair<BannerTone, String>?>(null)
    val msAuth = MutableStateFlow<MsAuthUi>(MsAuthUi.Idle)
    val msConfigured = BuildConfig.MS_CLIENT_ID.isNotBlank()
    private var pollJob: Job? = null

    fun select(uuid: String) = viewModelScope.launch { c.settings.selectAccount(uuid) }
    fun addOffline(name: String) = viewModelScope.launch {
        try {
            c.accounts.createOffline(name.trim())
            notice.value = BannerTone.Info to "Offline profile “${name.trim()}” created."
        } catch (e: Exception) {
            notice.value = BannerTone.Error to e.userMessage()
        }
    }
    fun remove(uuid: String) = viewModelScope.launch {
        try {
            c.accounts.remove(uuid)
            notice.value = BannerTone.Info to "Profile removed."
        } catch (e: Exception) {
            notice.value = BannerTone.Error to e.userMessage()
        }
    }

    fun startMicrosoft() {
        if (!msConfigured) {
            msAuth.value = MsAuthUi.Error(
                "Microsoft sign-in is not configured. Set NARO_MS_CLIENT_ID in local.properties or CI secrets and rebuild. See docs/MICROSOFT_AUTH.md.",
            )
            return
        }
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            try {
                msAuth.value = MsAuthUi.Working
                val code = c.accounts.beginMicrosoft()
                msAuth.value = MsAuthUi.Pending(code)
                val account = c.accounts.completeMicrosoft(code)
                c.settings.selectAccount(account.uuid)
                msAuth.value = MsAuthUi.Idle
                notice.value = BannerTone.Info to "Signed in as ${account.name}."
            } catch (e: Exception) {
                msAuth.value = MsAuthUi.Error(e.userMessage())
            }
        }
    }

    fun cancelMicrosoft() {
        pollJob?.cancel()
        msAuth.value = MsAuthUi.Idle
    }

    fun dismiss() { notice.value = null }
}

@Composable
fun AccountsScreen(container: AppContainer) {
    val vm = naroViewModel(container) { AccountsViewModel(it) }
    val accounts by vm.accounts.collectAsState()
    val settings by vm.selected.collectAsState()
    val notice by vm.notice.collectAsState()
    val ms by vm.msAuth.collectAsState()
    val colors = LocalNaroColors.current
    var name by remember { mutableStateOf("") }
    val uriHandler = LocalUriHandler.current

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { ScreenHeader("Accounts", "Offline profiles and Microsoft sign-in") }
        notice?.let { (tone, msg) ->
            item { Banner(if (tone == BannerTone.Error) "Error" else "Done", msg, tone) { NaroButton("OK", vm::dismiss, kind = ButtonKind.Quiet) } }
        }
        item {
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionLabel("Offline profile")
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it.take(16) },
                        label = { Text("Player name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    NaroButton(
                        "Create offline",
                        onClick = { if (name.isNotBlank()) { vm.addOffline(name); name = "" } },
                        enabled = name.isNotBlank(),
                    )
                    Text(
                        "Offline profiles use a vanilla-compatible UUID. They cannot join online-mode servers. Official skins/capes require Microsoft sign-in.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textDim,
                    )
                }
            }
        }
        item {
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel("Microsoft")
                    when (val state = ms) {
                        is MsAuthUi.Idle -> {
                            if (vm.msConfigured) {
                                Text(
                                    "Sign in with a Microsoft account that owns Minecraft Java Edition. Tokens are stored encrypted in the Android Keystore.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.text,
                                )
                                NaroButton("Sign in with Microsoft", onClick = { vm.startMicrosoft() })
                            } else {
                                Text(
                                    "Microsoft sign-in is not configured. Set NARO_MS_CLIENT_ID (Entra application client ID) in local.properties or CI secrets, then rebuild. See docs/MICROSOFT_AUTH.md.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.warning,
                                )
                            }
                        }
                        is MsAuthUi.Working -> Text("Requesting device code…", color = colors.textDim)
                        is MsAuthUi.Pending -> {
                            Text("Open the verification page and enter this code:", color = colors.text)
                            Mono(state.code.userCode)
                            Text(state.code.verificationUri, color = colors.accent, style = MaterialTheme.typography.bodyMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                NaroButton("Open browser", onClick = {
                                    try { uriHandler.openUri(state.code.verificationUri) } catch (_: Exception) { }
                                })
                                NaroButton("Cancel", onClick = { vm.cancelMicrosoft() }, kind = ButtonKind.Quiet)
                            }
                            Text("Waiting for approval (expires in ${state.code.expiresInSec}s)…", color = colors.textDim)
                        }
                        is MsAuthUi.Error -> {
                            Text(state.message, color = colors.danger, style = MaterialTheme.typography.bodyMedium)
                            NaroButton("Dismiss", onClick = { vm.cancelMicrosoft() }, kind = ButtonKind.Quiet)
                        }
                    }
                }
            }
        }
        item { SectionLabel("Saved profiles (${accounts.size})") }
        items(accounts, key = { it.uuid }) { acc ->
            AccountRow(
                acc = acc,
                selected = acc.uuid == settings.selectedAccountUuid,
                onSelect = { vm.select(acc.uuid) },
                onRemove = { vm.remove(acc.uuid) },
            )
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun AccountRow(acc: AccountEntity, selected: Boolean, onSelect: () -> Unit, onRemove: () -> Unit) {
    val colors = LocalNaroColors.current
    Panel(Modifier.fillMaxWidth(), accent = if (selected) colors.accent else null, onClick = onSelect) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(acc.name, style = MaterialTheme.typography.titleMedium, color = colors.text, modifier = Modifier.weight(1f))
                Tag(acc.type.uppercase(), if (acc.type == "msa") colors.success else colors.textDim)
                if (selected) Tag("ACTIVE", colors.accent)
            }
            Mono(acc.uuid)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!selected) NaroButton("Use", onClick = onSelect, kind = ButtonKind.Quiet)
                NaroButton("Remove", onClick = onRemove, kind = ButtonKind.Danger)
            }
        }
    }
}
