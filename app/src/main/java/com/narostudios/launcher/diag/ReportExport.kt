package com.narostudios.launcher.diag

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.narostudios.launcher.AppContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Builds shareable text (always redacted) and hands it to Android's share sheet through a FileProvider. */
object ReportExport {
    fun fileName(prefix: String) = "$prefix-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".txt"

    /** Full diagnostic report: device, recent launches, the latest crash report if any, and the launcher log tail. */
    suspend fun diagnosticReport(c: AppContainer, results: List<CheckResult>? = null): String = withContext(Dispatchers.IO) {
        val d = c.crashReporter.deviceInfo()
        val sb = StringBuilder("NARO LAUNCHER DIAGNOSTIC REPORT\nGenerated: ${Date()}\n")
        sb.append("\n==== Device ====\n${d.manufacturer} ${d.model}; Android ${d.androidRelease} (SDK ${d.sdk}); ABIs ${d.abis.joinToString()}\nRAM ${d.totalRamMb} MB total / ${d.availRamMb} MB available; GLES ${d.glEsVersion ?: "?"}; renderer ${d.glRenderer ?: "unknown"}\n")
        if (results != null) {
            sb.append("\n==== Diagnostics ====\n")
            results.forEach { sb.append("[${it.status}] ${it.title}: ${it.detail}\n") }
        }
        val sessions = c.sessions.list().take(10)
        sb.append("\n==== Recent launch attempts ====\n")
        if (sessions.isEmpty()) sb.append("none\n")
        sessions.forEach { s ->
            val m = s.meta
            sb.append("${s.id}  ${s.status}  ${m?.baseVersion ?: "?"} ${m?.loader ?: ""}  ${m?.profileType ?: ""}  last stage: ${s.state.lastCompleted?.label ?: "none"}  cause: ${s.result?.causeLabel ?: "-"}\n")
        }
        sessions.firstOrNull { it.result != null && it.status != SessionStatus.SUCCESS }?.let { s ->
            c.sessions.crashReport(s.id).takeIf { it.isFile }?.let { sb.append("\n==== Latest failed session report (${s.id}) ====\n").append(it.readText()) }
        }
        val launcherLog = File(c.logsDir, "launcher-main.log")
        if (launcherLog.isFile) sb.append("\n==== Launcher log (last 200 lines) ====\n").append(launcherLog.readLines().takeLast(200).joinToString("\n"))
        Redactor.redact(sb.toString())
    }

    fun shareText(context: Context, name: String, text: String, subject: String = "NARO Launcher diagnostics") {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 24 * 3600_000L }?.forEach { it.delete() }
        val f = File(dir, name).apply { writeText(Redactor.redact(text)) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_SUBJECT, subject)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Reads a log file's tail into entries without loading unbounded data. */
object LogReader {
    const val MAX_BYTES = 1_500_000L
    const val MAX_ENTRIES = 4000

    fun read(files: List<File>): List<LogEntry> {
        val all = ArrayList<LogEntry>()
        for (f in files.filter { it.isFile }) {
            val len = f.length()
            val text = java.io.RandomAccessFile(f, "r").use { raf ->
                val start = (len - MAX_BYTES).coerceAtLeast(0)
                raf.seek(start)
                val b = ByteArray((len - start).toInt()); raf.readFully(b)
                var s = String(b, Charsets.UTF_8)
                if (start > 0) s = s.substringAfter("\n", "")        // drop the partial first line
                s
            }
            all += LogFormat.parse(text)
        }
        return all.sortedBy { it.timeMillis }.takeLast(MAX_ENTRIES)
    }
}
