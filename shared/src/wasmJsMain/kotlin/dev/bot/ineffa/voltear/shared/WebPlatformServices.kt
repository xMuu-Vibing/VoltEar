package dev.bot.ineffa.voltear.shared

import androidx.compose.runtime.Composable
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.js

/** Browser implementation backed by localStorage and Blob anchor downloads. */
@OptIn(ExperimentalWasmJsInterop::class)
class WebPlatformServices : PlatformServices {
    override suspend fun loadSnapshotsJson(): String? = readLocalStorage(SNAPSHOT_STORAGE_KEY)

    override suspend fun saveSnapshotsJson(json: String): Result<Unit> {
        val error = writeLocalStorage(SNAPSHOT_STORAGE_KEY, json)
        return if (error.isEmpty()) {
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException(error))
        }
    }

    override fun exportText(
        fileName: String,
        mimeType: String,
        subject: String,
        content: String,
    ): Result<String> {
        val safeName = fileName.substringAfterLast('/').substringAfterLast('\\')
            .ifBlank { "voltear-export.txt" }
        val error = triggerDownload(safeName, mimeType, content)
        return if (error.isEmpty()) {
            Result.success("已下载 $safeName")
        } else {
            Result.failure(IllegalStateException(error))
        }
    }

    override fun copyText(label: String, text: String): Result<String> {
        val error = copyToClipboard(text)
        return if (error.isEmpty()) {
            Result.success("已复制到剪贴板")
        } else {
            Result.failure(IllegalStateException(error))
        }
    }

    private companion object {
        const val SNAPSHOT_STORAGE_KEY = "voltear_snapshots"
    }
}

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    // Browser builds do not intercept hardware back navigation.
}

@OptIn(ExperimentalWasmJsInterop::class)
private fun readLocalStorage(key: String): String? = js(
    """(() => { try { return window.localStorage.getItem(key); } catch (_e) { return null; } })()""",
)

@OptIn(ExperimentalWasmJsInterop::class)
private fun writeLocalStorage(key: String, value: String): String = js(
    """(() => { try { window.localStorage.setItem(key, value); return ''; } catch (e) { return (e && e.message) ? String(e.message) : 'localStorage 写入失败'; } })()""",
)

@OptIn(ExperimentalWasmJsInterop::class)
private fun triggerDownload(fileName: String, mimeType: String, content: String): String = js(
    """(() => {
        try {
            const type = mimeType.indexOf('charset') >= 0 ? mimeType : mimeType + ';charset=utf-8';
            const blob = new Blob([content], { type: type });
            const url = URL.createObjectURL(blob);
            const a = document.createElement('a');
            a.href = url;
            a.download = fileName;
            a.style.display = 'none';
            document.body.appendChild(a);
            a.click();
            document.body.removeChild(a);
            setTimeout(() => URL.revokeObjectURL(url), 1000);
            return '';
        } catch (e) {
            return (e && e.message) ? String(e.message) : '浏览器下载失败';
        }
    })()""",
)

@OptIn(ExperimentalWasmJsInterop::class)
private fun copyToClipboard(text: String): String = js(
    """(() => {
        try {
            if (typeof navigator !== 'undefined' && navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
                navigator.clipboard.writeText(text).catch(() => {});
                return '';
            }
            const textarea = document.createElement('textarea');
            textarea.value = text;
            textarea.setAttribute('readonly', '');
            textarea.style.position = 'fixed';
            textarea.style.opacity = '0';
            textarea.style.left = '-9999px';
            document.body.appendChild(textarea);
            textarea.select();
            const ok = document.execCommand('copy');
            document.body.removeChild(textarea);
            return ok ? '' : '浏览器拒绝访问剪贴板';
        } catch (e) {
            return (e && e.message) ? String(e.message) : '浏览器复制失败';
        }
    })()""",
)
