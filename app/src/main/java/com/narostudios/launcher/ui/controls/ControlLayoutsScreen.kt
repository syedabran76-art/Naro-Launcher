package com.narostudios.launcher.ui.controls

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.narostudios.engine.input.ControlAction
import com.narostudios.engine.input.ControlButtonSpec
import com.narostudios.engine.input.ControlLayoutProfile
import com.narostudios.engine.input.GlfwKeycodes
import com.narostudios.engine.input.TouchControlsView
import com.narostudios.launcher.AppContainer
import com.narostudios.launcher.data.settings.AppSettings
import com.narostudios.launcher.ui.components.Banner
import com.narostudios.launcher.ui.components.BannerTone
import com.narostudios.launcher.ui.components.ButtonKind
import com.narostudios.launcher.ui.components.NaroButton
import com.narostudios.launcher.ui.components.Panel
import com.narostudios.launcher.ui.components.Tag
import com.narostudios.launcher.ui.theme.Naro
import kotlinx.coroutines.launch

@Composable
fun ControlLayoutsScreen(container: AppContainer) {
    val scope = rememberCoroutineScope()
    val store = container.naroEngine.controls
    val settings by container.settings.settings.collectAsState(initial = AppSettings())
    var listTick by remember { mutableIntStateOf(0) }
    val profiles = remember(listTick) { store.listProfiles() }
    var editingName by remember(settings.selectedControlLayout) { mutableStateOf(settings.selectedControlLayout) }
    var profile by remember(editingName, listTick) { mutableStateOf(store.load(editingName)) }
    var selectedButtonId by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<Pair<BannerTone, String>?>(null) }
    var newLayoutOpen by remember { mutableStateOf(false) }
    var newLayoutName by remember { mutableStateOf("") }
    var addButtonOpen by remember { mutableStateOf(false) }

    val selectedSpec = profile.buttons.firstOrNull { it.id == selectedButtonId }

    val importPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                val cr = container.app.contentResolver
                val raw = cr.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: error("Could not read file")
                val docName = cr.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "imported_${System.currentTimeMillis()}"
                val imported = com.narostudios.engine.input.ZalithControlImporter.parse(raw, docName)
                store.save(imported)
                editingName = imported.name
                profile = imported
                listTick++
                scope.launch { container.settings.setControlLayout(imported.name) }
                notice = BannerTone.Info to "Imported '${imported.name}' (${imported.buttons.size} buttons) and set active"
            }.onFailure { e ->
                notice = BannerTone.Error to "Import failed: ${e.message}"
            }
        }
    }

    val exportPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            runCatching {
                val json = com.narostudios.engine.versions.EngineJson.encodeToString(
                    ControlLayoutProfile.serializer(),
                    profile,
                )
                container.app.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) }
                    ?: error("Could not write file")
                notice = BannerTone.Info to "Exported '${profile.name}.json'"
            }.onFailure { e ->
                notice = BannerTone.Error to "Export failed: ${e.message}"
            }
        }
    }

    Row(Modifier.fillMaxSize().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        // Left: Saved layouts list & actions
        Panel(Modifier.width(240.dp).fillMaxHeight()) {
            Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Control Layouts", style = MaterialTheme.typography.titleMedium, color = Naro.Paper)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NaroButton("New", { newLayoutName = ""; newLayoutOpen = true }, kind = ButtonKind.Quiet, icon = Icons.Rounded.Add, modifier = Modifier.weight(1f))
                    NaroButton(
                        "Copy",
                        {
                            val copied = store.duplicate(editingName, "${editingName}_copy")
                            editingName = copied.name
                            listTick++
                            notice = BannerTone.Info to "Created ${copied.name}"
                        },
                        kind = ButtonKind.Quiet,
                        icon = Icons.Rounded.ContentCopy,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NaroButton("Import", { importPicker.launch(arrayOf("application/json", "*/*")) }, kind = ButtonKind.Quiet, modifier = Modifier.weight(1f))
                    NaroButton("Export", { exportPicker.launch("${profile.name}.json") }, kind = ButtonKind.Quiet, modifier = Modifier.weight(1f))
                }

                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(profiles, key = { it }) { name ->
                        val isEditing = name == editingName
                        val isActive = name == settings.selectedControlLayout
                        Surface(
                            shape = Naro.CutSmall,
                            color = if (isEditing) Naro.EmberContainer else Naro.PanelHigh,
                            border = BorderStroke(0.75.dp, if (isEditing) Naro.Ember else Naro.Line),
                            modifier = Modifier.fillMaxWidth().clickable {
                                editingName = name
                                selectedButtonId = null
                            },
                        ) {
                            Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(name, color = Naro.Paper, style = MaterialTheme.typography.bodyMedium)
                                    if (isActive) Tag("Active", Naro.Lichen)
                                }
                                if (name != "default") {
                                    IconButton(onClick = {
                                        store.delete(name)
                                        if (editingName == name) editingName = "default"
                                        if (isActive) scope.launch { container.settings.setControlLayout("default") }
                                        listTick++
                                    }) {
                                        Icon(Icons.Rounded.DeleteOutline, "Delete", tint = Naro.PaperDim)
                                    }
                                }
                            }
                        }
                    }
                }

                NaroButton(
                    text = if (editingName == settings.selectedControlLayout) "Active Layout" else "Use This Layout",
                    onClick = {
                        scope.launch {
                            store.save(profile)
                            container.settings.setControlLayout(editingName)
                            notice = BannerTone.Info to "Set '$editingName' as active HUD layout"
                        }
                    },
                    icon = Icons.Rounded.Check,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // Right: Visual HUD editor
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            notice?.let { (tone, msg) ->
                Banner(title = "Control Layout", body = msg, tone = tone) {
                    NaroButton("OK", { notice = null }, kind = ButtonKind.Quiet)
                }
            }

            // Editor toolbar
            Panel(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    NaroButton("+ Button", { addButtonOpen = true }, kind = ButtonKind.Quiet, icon = Icons.Rounded.Add)
                    FilterChip(
                        selected = profile.useVirtualJoystick,
                        onClick = { profile = profile.copy(useVirtualJoystick = !profile.useVirtualJoystick) },
                        label = { Text("Joystick") },
                    )
                    FilterChip(
                        selected = profile.showHotbar,
                        onClick = { profile = profile.copy(showHotbar = !profile.showHotbar) },
                        label = { Text("Hotbar") },
                    )
                    Spacer(Modifier.weight(1f))
                    NaroButton("Reset", {
                        profile = ControlLayoutProfile(name = editingName)
                        selectedButtonId = null
                    }, kind = ButtonKind.Quiet, icon = Icons.Rounded.RestartAlt)
                    NaroButton("Save", {
                        store.save(profile)
                        notice = BannerTone.Info to "Saved layout '$editingName'"
                    }, icon = Icons.Rounded.Save)
                }
            }

            // Interactive HUD Canvas
            Panel(Modifier.weight(1f).fillMaxWidth()) {
                Box(Modifier.fillMaxSize()) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            TouchControlsView(
                                context = ctx,
                                bridgeProvider = { null },
                                onProfileChanged = { updated -> profile = updated },
                            ).apply {
                                editMode = true
                                controlsVisible = true
                                this.profile = profile
                                this.selectedButtonId = selectedButtonId
                                this.onButtonSelected = { spec -> selectedButtonId = spec?.id }
                            }
                        },
                        update = { view ->
                            if (view.profile != profile) view.profile = profile
                            if (view.selectedButtonId != selectedButtonId) view.selectedButtonId = selectedButtonId
                        },
                    )
                    Text(
                        "Drag buttons to move · Tap a button to resize or remove",
                        color = Naro.PaperDim,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 6.dp),
                    )
                }
            }

            // Selected button inspector
            if (selectedSpec != null) {
                Panel(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("Button: ${selectedSpec.label}", color = Naro.Paper, style = MaterialTheme.typography.labelLarge)
                        Text("Size", color = Naro.PaperDim, style = MaterialTheme.typography.labelSmall)
                        Slider(
                            value = selectedSpec.widthDp,
                            onValueChange = { newW ->
                                val w = newW.coerceIn(36f, 120f)
                                profile = profile.copy(
                                    buttons = profile.buttons.map {
                                        if (it.id == selectedSpec.id) it.copy(widthDp = w, heightDp = w) else it
                                    },
                                )
                            },
                            valueRange = 36f..110f,
                            modifier = Modifier.weight(1f),
                        )
                        NaroButton(
                            "Remove",
                            {
                                profile = profile.copy(buttons = profile.buttons.filterNot { it.id == selectedSpec.id })
                                selectedButtonId = null
                            },
                            kind = ButtonKind.Quiet,
                            icon = Icons.Rounded.DeleteOutline,
                        )
                    }
                }
            }
        }
    }

    if (newLayoutOpen) {
        AlertDialog(
            onDismissRequest = { newLayoutOpen = false },
            title = { Text("New Control Layout") },
            text = {
                OutlinedTextField(
                    value = newLayoutName,
                    onValueChange = { newLayoutName = it },
                    label = { Text("Layout name") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val clean = newLayoutName.trim().replace(Regex("[^A-Za-z0-9_-]"), "_")
                    if (clean.isNotEmpty()) {
                        val created = ControlLayoutProfile(name = clean)
                        store.save(created)
                        editingName = clean
                        listTick++
                    }
                    newLayoutOpen = false
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { newLayoutOpen = false }) { Text("Cancel") } },
        )
    }

    if (addButtonOpen) {
        val presets = listOf(
            ControlButtonSpec("btn_f3_${System.currentTimeMillis()}", "F3", ControlAction.Key(GlfwKeycodes.KEY_F3), 0.5f, 0.25f, 52f, 42f),
            ControlButtonSpec("btn_f5_${System.currentTimeMillis()}", "F5", ControlAction.Key(GlfwKeycodes.KEY_F5), 0.58f, 0.25f, 52f, 42f),
            ControlButtonSpec("btn_tab_${System.currentTimeMillis()}", "Tab", ControlAction.Key(GlfwKeycodes.KEY_TAB), 0.42f, 0.25f, 56f, 42f),
            ControlButtonSpec("btn_drop_${System.currentTimeMillis()}", "Drop", ControlAction.Key(GlfwKeycodes.KEY_Q), 0.72f, 0.45f, 56f, 46f),
            ControlButtonSpec("btn_swap_${System.currentTimeMillis()}", "Offhand", ControlAction.Key(GlfwKeycodes.KEY_F), 0.64f, 0.45f, 64f, 46f),
            ControlButtonSpec("btn_chat_${System.currentTimeMillis()}", "Chat", ControlAction.Key(GlfwKeycodes.KEY_T), 0.5f, 0.16f, 56f, 42f),
            ControlButtonSpec("btn_esc_${System.currentTimeMillis()}", "Esc", ControlAction.Key(GlfwKeycodes.KEY_ESCAPE), 0.35f, 0.16f, 56f, 42f),
        )
        AlertDialog(
            onDismissRequest = { addButtonOpen = false },
            title = { Text("Add HUD Button") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    presets.forEach { preset ->
                        Surface(
                            shape = Naro.CutSmall,
                            color = Naro.PanelHigh,
                            modifier = Modifier.fillMaxWidth().clickable {
                                profile = profile.copy(buttons = profile.buttons + preset)
                                selectedButtonId = preset.id
                                addButtonOpen = false
                            },
                        ) {
                            Text(preset.label, color = Naro.Paper, modifier = Modifier.padding(12.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { addButtonOpen = false }) { Text("Close") } },
        )
    }
}
