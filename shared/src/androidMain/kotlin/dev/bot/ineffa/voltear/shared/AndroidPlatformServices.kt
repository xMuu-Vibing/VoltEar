package dev.bot.ineffa.voltear.shared

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/** Android implementation of snapshot persistence, text export, and system back handling. */
class AndroidPlatformServices(context: Context) : PlatformServices {
    private val appContext = context.applicationContext
    private val snapshotFile = File(appContext.filesDir, SNAPSHOT_FILE_NAME)

    override suspend fun loadSnapshotsJson(): String? = withContext(Dispatchers.IO) {
        if (snapshotFile.exists()) {
            return@withContext try {
                snapshotFile.readText(Charsets.UTF_8)
            } catch (_: Exception) {
                null
            }
        }
        val legacy = try {
            appContext.getSharedPreferences(LEGACY_PREF_NAME, Context.MODE_PRIVATE)
                .getString(LEGACY_PREF_KEY, null)
        } catch (_: Exception) {
            null
        } ?: return@withContext null

        writeAtomically(legacy)
        legacy
    }

    override suspend fun saveSnapshotsJson(json: String): Result<Unit> = withContext(Dispatchers.IO) {
        writeAtomically(json)
    }

    override fun exportText(
        fileName: String,
        mimeType: String,
        subject: String,
        content: String,
    ): Result<String> = try {
        val safeName = fileName.substringAfterLast('/').substringAfterLast('\\')
            .ifBlank { "voltear-export.txt" }
        val dir = File(appContext.cacheDir, EXPORT_DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, safeName)
        file.writeText(content, Charsets.UTF_8)

        val uri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            file,
        )
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            clipData = ClipData.newRawUri(subject, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, subject).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        appContext.startActivity(chooser)
        Result.success("已生成 $safeName")
    } catch (e: Exception) {
        Result.failure(e)
    }

    override fun copyText(label: String, text: String): Result<String> = try {
        val clipboard = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            ?: return Result.failure(IllegalStateException("剪贴板服务不可用"))
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        Result.success("已复制到剪贴板")
    } catch (e: Exception) {
        Result.failure(e)
    }

    private fun writeAtomically(json: String): Result<Unit> {
        val parent = snapshotFile.parentFile ?: appContext.filesDir
        if (!parent.exists() && !parent.mkdirs() && !parent.exists()) {
            return Result.failure(IllegalStateException("无法创建快照目录: ${parent.absolutePath}"))
        }
        val tmp = File(parent, "$SNAPSHOT_FILE_NAME.tmp")
        return try {
            FileOutputStream(tmp).use { fos ->
                fos.write(json.toByteArray(Charsets.UTF_8))
                fos.fd.sync()
            }
            if (!tmp.renameTo(snapshotFile)) {
                if (snapshotFile.exists()) {
                    snapshotFile.delete()
                }
                if (!tmp.renameTo(snapshotFile)) {
                    tmp.copyTo(snapshotFile, overwrite = true)
                    tmp.delete()
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            try {
                tmp.delete()
            } catch (_: Exception) {
            }
            Result.failure(e)
        }
    }

    private companion object {
        const val SNAPSHOT_FILE_NAME = "snapshots.json"
        const val LEGACY_PREF_NAME = "voltear_snapshots"
        const val LEGACY_PREF_KEY = "items"
        const val EXPORT_DIR_NAME = "logs"
    }
}

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    BackHandler(enabled = enabled, onBack = onBack)
}
