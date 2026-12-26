package com.narostudios.launcher.ui.customize

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.narostudios.launcher.AppContainer
import com.narostudios.launcher.core.BlockReason
import com.narostudios.launcher.core.NaroException
import com.narostudios.launcher.data.db.AccountEntity
import com.narostudios.launcher.data.db.CapeEntity
import com.narostudios.launcher.launcher.accounts.DeviceCode
import com.narostudios.launcher.ui.components.Banner
import com.narostudios.launcher.ui.components.BannerTone
import com.narostudios.launcher.ui.components.ButtonKind
import com.narostudios.launcher.ui.components.EmptyState
import com.narostudios.launcher.ui.components.Mono
import com.narostudios.launcher.ui.components.NaroButton
import com.narostudios.launcher.ui.components.Panel
import com.narostudios.launcher.ui.components.ProgressStrip
import com.narostudios.launcher.ui.components.ScreenHeader
import com.narostudios.launcher.ui.components.SectionLabel
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Checkroom
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.Person
import com.narostudios.launcher.ui.components.PlayerFaceAvatar
import com.narostudios.launcher.ui.components.RailTab
import com.narostudios.launcher.ui.components.Tag
import com.narostudios.launcher.ui.components.ZalithRailScaffold
import com.narostudios.launcher.ui.naroViewModel
import com.narostudios.launcher.ui.theme.Naro
import com.narostudios.launcher.ui.userMessage
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

data class CustomizeUi(val accounts: List<AccountEntity> = emptyList(), val selected: AccountEntity? = null, val capes: List<CapeEntity> = emptyList())

sealed interface MsLogin {
    data object Idle : MsLogin
    data object Requesting : MsLogin
    data class Waiting(val code: DeviceCode) : MsLogin
}

class CustomizeViewModel(private val c: AppContainer) : ViewModel() {
    val ui = combine(c.accounts.accounts, c.settings.settings, c.skins.capeList) { accs, s, capes ->
        CustomizeUi(accs, accs.firstOrNull { it.uuid == s.selectedAccountUuid } ?: accs.firstOrNull(), capes)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CustomizeUi())

    val notice = MutableStateFlow<Pair<BannerTone, String>?>(null)
    val ms = MutableStateFlow<MsLogin>(MsLogin.Idle)
    val microsoftConfigured get() = c.accounts.microsoftConfigured
    private var loginJob: Job? = null

    fun say(tone: BannerTone, msg: String) { notice.value = tone to msg }
    fun dismiss() { notice.value = null }

    fun createOffline(name: String) = viewModelScope.launch {
        try { c.accounts.createOffline(name) } catch (e: Exception) { say(BannerTone.Error, e.userMessage()) }
    }
    fun select(uuid: String) = viewModelScope.launch { c.accounts.select(uuid) }
    fun remove(uuid: String) = viewModelScope.launch { c.accounts.remove(uuid) }
    fun rename(uuid: String, name: String) = viewModelScope.launch {
        try { c.accounts.renameOffline(uuid, name); say(BannerTone.Info, "Profile renamed.") } catch (e: Exception) { say(BannerTone.Error, e.userMessage()) }
    }

    fun startMicrosoft() {
        loginJob?.cancel()
        ms.value = MsLogin.Requesting
        loginJob = viewModelScope.launch {
            try {
                val code = c.accounts.beginMicrosoft()
                ms.value = MsLogin.Waiting(code)
                val acc = c.accounts.completeMicrosoft(code)
                say(BannerTone.Info, "Signed in as ${acc.name}.")
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: NaroException.Blocked) { say(BannerTone.Warning, e.message ?: "Blocked") }
            catch (e: Exception) { say(BannerTone.Error, e.userMessage()) }
            ms.value = MsLogin.Idle
        }
    }
    fun cancelMicrosoft() { loginJob?.cancel(); ms.value = MsLogin.Idle }

    fun importSkin(uri: Uri, slim: Boolean?) = viewModelScope.launch {
        val acc = ui.value.selected ?: return@launch say(BannerTone.Warning, "Create a profile first.")
        try { c.skins.importSkin(acc, uri, slim); say(BannerTone.Info, "Skin imported to your library.") }
        catch (e: Exception) { say(BannerTone.Error, e.userMessage()) }
    }

    fun setSlim(acc: AccountEntity, slim: Boolean) = viewModelScope.launch {
        c.db.accounts().upsert(acc.copy(skinModel = if (slim) "slim" else "classic"))
    }

    fun uploadSkin() = viewModelScope.launch {
        val acc = ui.value.selected ?: return@launch
        val path = acc.skinPath ?: return@launch say(BannerTone.Warning, "Import a skin first.")
        try {
            val bearer = c.accounts.bearerFor(acc) ?: throw NaroException.Blocked(BlockReason.NOT_SIGNED_IN, "Uploading needs a Microsoft profile. Offline profiles keep skins on this device only.")
            c.minecraftServices.uploadSkin(bearer, File(path), acc.skinModel == "slim")
            say(BannerTone.Info, "Skin uploaded to your Minecraft profile.")
        } catch (e: NaroException.Blocked) { say(BannerTone.Warning, e.message ?: "Blocked") }
        catch (e: Exception) { say(BannerTone.Error, e.userMessage()) }
    }

    fun importCape(uri: Uri, name: String) = viewModelScope.launch {
        try { c.skins.importCape(name, uri); say(BannerTone.Info, "Cape added to your library.") }
        catch (e: Exception) { say(BannerTone.Error, e.userMessage()) }
    }
    fun deleteCape(cape: CapeEntity) = viewModelScope.launch { c.skins.deleteCape(cape) }

    /** Official capes owned by the account, with an activate action. */
    fun activateOfficialCape() = viewModelScope.launch {
        val acc = ui.value.selected ?: return@launch
        try {
            val bearer = c.accounts.bearerFor(acc) ?: throw NaroException.Blocked(BlockReason.NOT_SIGNED_IN, "Only Microsoft profiles own official capes.")
            val profile = c.minecraftServices.profile(bearer)
            val cape = profile.capes.firstOrNull() ?: return@launch say(BannerTone.Info, "This account owns no official capes.")
            c.minecraftServices.setActiveCape(bearer, cape.id)
            say(BannerTone.Info, "Activated cape ${cape.alias.ifBlank { cape.id }}.")
        } catch (e: NaroException.Blocked) { say(BannerTone.Warning, e.message ?: "Blocked") }
        catch (e: Exception) { say(BannerTone.Error, e.userMessage()) }
    }
}

private val renaming = androidx.compose.runtime.mutableStateOf<AccountEntity?>(null)
private val removing = androidx.compose.runtime.mutableStateOf<AccountEntity?>(null)

private enum class Tab(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    PROFILES("Accounts", Icons.Rounded.Person),
    SKINS("Skins", Icons.Rounded.Face),
    CAPES("Capes", Icons.Rounded.Checkroom),
}

@Composable
fun CustomizeScreen(container: AppContainer) {
    val vm = naroViewModel(container) { CustomizeViewModel(it) }
    val ui by vm.ui.collectAsState()
    val notice by vm.notice.collectAsState()
    var tab by rememberSaveable { mutableStateOf(Tab.PROFILES) }
    val tabs = Tab.entries.map { RailTab(it, it.label, it.icon) }

    ZalithRailScaffold(tabs = tabs, selected = tab, onSelect = { tab = it }) { pad ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = pad, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { ScreenHeader("Identity & Wardrobe", tab.label) }
            notice?.let { (tone, msg) ->
                item {
                    Banner(
                        when (tone) {
                            BannerTone.Error -> "Something went wrong"
                            BannerTone.Warning -> "Can't do that yet"
                            else -> "Done"
                        },
                        msg,
                        tone,
                    ) { NaroButton("OK", vm::dismiss, kind = ButtonKind.Quiet) }
                }
            }
            when (tab) {
                Tab.PROFILES -> profilesTab(vm, ui)
                Tab.SKINS -> skinTab(vm, ui)
                Tab.CAPES -> capesTab(vm, ui)
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
    removing.value?.let { a ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { removing.value = null },
            title = { Text("Delete profile ${a.name}?") },
            text = { Text(if (a.type == "microsoft") "This signs the account out of NARO on this device and deletes its stored tokens. Your Microsoft account is not affected." else "This removes the offline profile and its skin from NARO. Worlds are not deleted.") },
            confirmButton = { androidx.compose.material3.TextButton({ vm.remove(a.uuid); removing.value = null }) { Text("Delete", color = Naro.Rust) } },
            dismissButton = { androidx.compose.material3.TextButton({ removing.value = null }) { Text("Cancel") } },
        )
    }
    renaming.value?.let { a ->
        var name by remember(a.uuid) { mutableStateOf(a.name) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { renaming.value = null },
            title = { Text("Rename ${a.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Player name") }, supportingText = { Text("3–16 letters, numbers or underscores") })
                    Text("Offline UUIDs come from the name, so a renamed profile is a new player identity: existing worlds stay, but per-player data inside old worlds (like inventories) will not follow.", style = MaterialTheme.typography.labelSmall)
                }
            },
            confirmButton = { androidx.compose.material3.TextButton({ vm.rename(a.uuid, name); renaming.value = null }, enabled = name.length in 3..16 && name != a.name) { Text("Rename") } },
            dismissButton = { androidx.compose.material3.TextButton({ renaming.value = null }) { Text("Cancel") } },
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.profilesTab(vm: CustomizeViewModel, ui: CustomizeUi) {
    item { OfflineCreator(vm::createOffline) }
    item { MicrosoftCard(vm) }
    item { SectionLabel("Your profiles") }
    if (ui.accounts.isEmpty()) item { EmptyState("No profiles", "Create an offline profile to start playing.") }
    items(ui.accounts, key = { it.uuid }) { a ->
        Panel(Modifier.fillMaxWidth(), accent = if (a.uuid == ui.selected?.uuid) Naro.Ember.copy(alpha = 0.6f) else null, onClick = { vm.select(a.uuid) }) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PlayerFaceAvatar(name = a.name, skinPath = a.skinPath, size = 40.dp)
                Column(Modifier.weight(1f)) {
                    Text(a.name, color = Naro.Paper, style = MaterialTheme.typography.titleMedium)
                    Mono(a.uuid.take(8) + "…", Naro.PaperDim)
                }
                Tag(a.type, if (a.type == "microsoft") Naro.Lichen else Naro.PaperDim)
                if (a.uuid == ui.selected?.uuid) Tag("Active", Naro.Ember)
                if (a.type == "offline") NaroButton("Rename", { renaming.value = a }, kind = ButtonKind.Quiet)
                NaroButton("Remove", { removing.value = a }, kind = ButtonKind.Danger)
            }
        }
    }
}

@Composable
private fun OfflineCreator(onCreate: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Offline profile", style = MaterialTheme.typography.titleMedium, color = Naro.Paper)
            Text("Plays single-player and offline-mode servers. No account needed.", color = Naro.PaperDim, style = MaterialTheme.typography.bodyMedium)
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Player name") },
                supportingText = { Text("3–16 letters, numbers or underscores") })
            NaroButton("Create", { onCreate(name); name = "" }, enabled = name.length in 3..16)
        }
    }
}

@Composable
private fun MicrosoftCard(vm: CustomizeViewModel) {
    val state by vm.ms.collectAsState()
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Microsoft account", style = MaterialTheme.typography.titleMedium, color = Naro.Paper)
            if (!vm.microsoftConfigured) {
                Banner(
                    "Microsoft sign-in unavailable in this build",
                    "This APK was built without a Microsoft Entra Client ID (NARO_MS_CLIENT_ID). You can still play with an Offline profile, or rebuild with NARO_MS_CLIENT_ID set in GitHub Secrets / local.properties.",
                    BannerTone.Warning,
                )
                return@Column
            }
            when (val s = state) {
                MsLogin.Idle -> NaroButton("Sign in", vm::startMicrosoft)
                MsLogin.Requesting -> ProgressStrip(null)
                is MsLogin.Waiting -> {
                    Text("Open ${s.code.verificationUri} and enter:", color = Naro.PaperDim)
                    Text(s.code.userCode, color = Naro.Ember, style = MaterialTheme.typography.headlineMedium, fontFamily = Naro.Mono)
                    ProgressStrip(null)
                    NaroButton("Cancel", vm::cancelMicrosoft, kind = ButtonKind.Quiet)
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.skinTab(vm: CustomizeViewModel, ui: CustomizeUi) {
    val acc = ui.selected
    if (acc == null) { item { EmptyState("No profile selected", "Create a profile first, then give it a skin.") }; return }
    item { SkinCard(vm, acc) }
}

@Composable
private fun SkinCard(vm: CustomizeViewModel, acc: AccountEntity) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) vm.importSkin(uri, null) }
    val bitmap = remember(acc.skinPath, acc.skinPath?.let { File(it).lastModified() }) { acc.skinPath?.let { p -> File(p).takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() } } }
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(acc.name, style = MaterialTheme.typography.titleMedium, color = Naro.Paper)
            if (bitmap != null) SkinFrontPreview(bitmap, slim = acc.skinModel == "slim", modifier = Modifier.fillMaxWidth())
            else Text("No skin imported. Import a 64×64 PNG.", color = Naro.PaperDim)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Slim arms", color = Naro.Paper, modifier = Modifier.weight(1f))
                Switch(acc.skinModel == "slim", { vm.setSlim(acc, it) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NaroButton("Import PNG", { picker.launch("image/png") })
                NaroButton("Upload", vm::uploadSkin, kind = ButtonKind.Quiet, enabled = bitmap != null && acc.type == "microsoft")
            }
            Text(
                if (acc.type == "microsoft") "Upload sends this skin to your Minecraft profile via Mojang's API."
                else "Offline profiles can't change their in-game skin without a skin-server mod; skins stay in your library here.",
                color = Naro.PaperDim, style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.capesTab(vm: CustomizeViewModel, ui: CustomizeUi) {
    item { CapeImporter(vm) }
    item { SectionLabel("Library") }
    if (ui.capes.isEmpty()) item { EmptyState("No capes", "Import a 64×32 cape PNG.") }
    items(ui.capes, key = { it.id }) { cape ->
        val bmp = remember(cape.path) { BitmapFactory.decodeFile(cape.path)?.asImageBitmap() }
        Panel(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                if (bmp != null) CapeBackPreview(bmp, Modifier.width(60.dp))
                Text(cape.name, color = Naro.Paper, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                NaroButton("Delete", { vm.deleteCape(cape) }, kind = ButtonKind.Danger)
            }
        }
    }
    item { SectionLabel("Official capes") }
    item {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Activate the first cape owned by the selected Microsoft profile.", color = Naro.PaperDim, style = MaterialTheme.typography.bodyMedium)
            NaroButton("Activate official cape", vm::activateOfficialCape, kind = ButtonKind.Quiet, enabled = ui.selected?.type == "microsoft")
        }
    }
}

@Composable
private fun CapeImporter(vm: CustomizeViewModel) {
    var name by rememberSaveable { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) vm.importCape(uri, name) }
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Cape name") })
            NaroButton("Import PNG", { picker.launch("image/png") })
        }
    }
}
