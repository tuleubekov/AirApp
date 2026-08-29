package com.berg.airapp.day15.platform

import android.content.Context
import android.content.Intent
import com.berg.airapp.day15.domain.LlmCallLog
import com.berg.airapp.day15.domain.LogExporter
import com.berg.airapp.day15.domain.LogSharer
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Writes the export to the cache directory and opens the system share sheet.
 *
 * Takes the *application* context: the previous version captured the Activity's, from a coroutine
 * that outlives a configuration change. Formatting concatenates every prompt and response of the
 * session, so it runs off the main thread.
 */
class AndroidLogSharer(private val context: Context) : LogSharer {

    override suspend fun share(logs: List<LlmCallLog>) {
        val uri = withContext(Dispatchers.IO) {
            val file = File(context.cacheDir, LogExporter.fileName())
            file.writeText(LogExporter.format(logs))
            FileProvider.getUriForFile(context, "${context.packageName}.day15.fileprovider", file)
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "LLM Log — ${logs.size} вызовов")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        // NEW_TASK is required because this is the application context, not an Activity's.
        context.startActivity(
            Intent.createChooser(intent, "Отправить лог").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    override suspend fun clearExports() = withContext(Dispatchers.IO) {
        context.cacheDir.listFiles()
            ?.filter { it.name.startsWith("llm_log_") && it.extension == "txt" }
            ?.forEach { it.delete() }
        Unit
    }
}
