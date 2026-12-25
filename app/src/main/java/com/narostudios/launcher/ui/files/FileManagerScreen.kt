package com.narostudios.launcher.ui.files

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.narostudios.launcher.AppContainer
import com.narostudios.launcher.core.LauncherPaths
import com.narostudios.launcher.core.NaroDocumentsProvider
import com.narostudios.launcher.ui.components.Banner
import com.narostudios.launcher.ui.components.BannerTone
import com.narostudios.launcher.ui.components.ButtonKind
import com.narostudios.launcher.ui.components.Mono
import com.narostudios.launcher.ui.components.NaroButton
import com.narostudios.launcher.ui.components.Panel
import com.narostudios.launcher.ui.components.formatBytes
import com.narostudios.launcher.ui.theme.Naro
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun FileManagerScreen(container: AppContainer) {
    val scope = rememberCoroutineScope()
    var refreshTick by remember { mutableIntStateOf(0) }
    val rootDir = remember(refreshTick) { container.paths.gameRoot }
    var currentDir by remember(rootDir) { mutableStateOf(rootDir) }
    var notice by remember { mutableStateOf<Pair<BannerTone, String>?>(null) }
    var previewFile by remember { mutableStateOf<Pair<String, String>?>(null) }
    var newFolderOpen by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<File?>(null) }

    val hasAllFiles = LauncherPaths.hasAllFilesAccess(container.app)

    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val imported = withContext(Dispatchers.IO) {
                    val name = container.app.contentResolver.query(uri, null, null, null, null)?.use { c ->
                        val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
                    } ?: "imported_${System.currentTimeMillis()}"
                    val dest = File(currentDir, name)
                    container.app.contentResolver.openInputStream(uri)?.use { input ->
                        dest.outputStream().use { out -> input.copyTo(out) }
                    } ?: error("Cannot read selected file")
                    dest.name
                }
                notice = BannerTone.Info to "Imported $imported into ${currentDir.name}"
                refreshTick++
            }
        }
    }

    val entries = remember(currentDir, refreshTick) {
        currentDir.listFiles()
            ?.sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() }))
            .orEmpty()
    }

    Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!hasAllFiles) {
            Banner(
                title = "All Files Access",
                body = "Storage is currently app-scoped (${container.paths.gameRoot.absolutePath}). Grant All Files Access to use /storage/emulated/0/NaroLauncher without root.",
                tone = BannerTone.Info,
            ) {
                NaroButton("Grant Access", {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        runCatching {
                            container.app.startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                    Uri.parse("package:${container.app.packageName}"),
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    }
                }, kind = ButtonKind.Quiet)
            }
        }

        notice?.let { (tone, msg) ->
            Banner(title = "Files", body = msg, tone = tone) {
                NaroButton("Dismiss", { notice = null }, kind = ButtonKind.Quiet)
            }
        }

        Panel(Modifier.fillMaxWidth()) {
            Row(
                Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (currentDir.canonicalPath != rootDir.canonicalPath) {
                    IconButton(onClick = { currentDir = currentDir.parentFile ?: rootDir }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Up", tint = Naro.Paper)
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text("Main Directory", style = MaterialTheme.typography.titleMedium, color = Naro.Paper)
                    Mono(currentDir.absolutePath)
                }
                NaroButton("Import", { importPicker.launch(arrayOf("*/*")) }, kind = ButtonKind.Quiet, icon = Icons.Rounded.UploadFile)
                NaroButton("New Folder", { newFolderName = ""; newFolderOpen = true }, kind = ButtonKind.Quiet, icon = Icons.Rounded.CreateNewFolder)
                NaroButton(
                    "System Files",
                    {
                        val ok = runCatching {
                            container.app.startActivity(NaroDocumentsProvider.openMainDirectoryIntent(container.app))
                        }.isSuccess
                        if (!ok) {
                            notice = BannerTone.Warning to "No external DocumentsUI app handled the request; use this built-in file manager."
                        }
                    },
                    kind = ButtonKind.Quiet,
                    icon = Icons.AutoMirrored.Rounded.OpenInNew,
                )
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(entries, key = { it.absolutePath }) { f ->
                Surface(
                    shape = Naro.CutSmall,
                    color = Naro.Panel,
                    border = androidx.compose.foundation.BorderStroke(0.75.dp, Naro.Line),
                    modifier = Modifier.fillMaxWidth().clickable {
                        if (f.isDirectory) {
                            currentDir = f
                        } else if (f.length() <= 512 * 1024 && f.extension.lowercase() in setOf("txt", "log", "json", "cfg", "toml", "properties", "yml", "yaml")) {
                            previewFile = f.name to runCatching { f.readText() }.getOrElse { "Cannot read file: ${it.message}" }
                        } else {
                            notice = BannerTone.Info to "${f.name} (${formatBytes(f.length())})"
                        }
                    },
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = if (f.isDirectory) Icons.Rounded.Folder else Icons.Rounded.Description,
                            contentDescription = null,
                            tint = if (f.isDirectory) Naro.Ember else Naro.PaperDim,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(f.name, color = Naro.Paper, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (f.isDirectory) "${f.listFiles()?.size ?: 0} items" else formatBytes(f.length()),
                                color = Naro.PaperDim,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                        IconButton(onClick = { deleteTarget = f }) {
                            Icon(Icons.Rounded.DeleteOutline, "Delete", tint = Naro.PaperDim)
                        }
                    }
                }
            }
        }
    }

    if (newFolderOpen) {
        AlertDialog(
            onDismissRequest = { newFolderOpen = false },
            title = { Text("Create Folder") },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    label = { Text("Folder name") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val clean = newFolderName.trim().replace("/", "_")
                    if (clean.isNotEmpty()) {
                        File(currentDir, clean).mkdirs()
                        refreshTick++
                    }
                    newFolderOpen = false
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { newFolderOpen = false }) { Text("Cancel") } },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete ${target.name}?") },
            text = { Text("This permanently deletes ${target.absolutePath}.") },
            confirmButton = {
                TextButton(onClick = {
                    target.deleteRecursively()
                    deleteTarget = null
                    refreshTick++
                }) { Text("Delete", color = Naro.Rust) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } },
        )
    }

    previewFile?.let { (name, content) ->
        AlertDialog(
            onDismissRequest = { previewFile = null },
            title = { Text(name) },
            text = {
                Column(Modifier.height(260.dp)) {
                    LazyColumn { item { Mono(content.take(12_000)) } }
                }
            },
            confirmButton = { TextButton(onClick = { previewFile = null }) { Text("Close") } },
        )
    }
}
