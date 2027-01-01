package com.hongtai.qimao

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.TakePicture
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import com.hongtai.qimao.data.MAX_VISIT_PHOTOS
import com.hongtai.qimao.data.VisitPhoto
import com.hongtai.qimao.data.preparePhoto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class VisitCameraProvider : FileProvider()

/** Owned by the registration route, not the composition hidden by the application lock. */
internal class PhotoEditor(
    private val app: HongtaiApp, private val scope: CoroutineScope, private val message: (String) -> Unit
) {
    private class Request(val before: List<VisitPhoto>) {
        var file: File? = null
        var uri: Uri? = null
    }

    private var pending: Request? = null
    var busy by mutableStateOf(false)
        private set
    // null = no edits; an explicit empty list removes all pictures on save. Never put bytes in a Bundle.
    var edited by mutableStateOf<List<VisitPhoto>?>(null)
        private set

    fun remove(current: List<VisitPhoto>, index: Int) {
        if (!busy) edited = current.filterIndexed { at, _ -> at != index }
    }

    fun choose(current: List<VisitPhoto>, camera: Boolean, start: (Intent) -> Unit) {
        val remaining = MAX_VISIT_PHOTOS - current.size
        if (busy || remaining <= 0) return
        val request = Request(current)
        busy = true
        scope.launch {
            var started = false
            try {
                val intent = if (camera) withContext(Dispatchers.IO) {
                    val file = app.newCapture()
                    request.file = file
                    val uri = FileProvider.getUriForFile(app, "${app.packageName}.visitphotos", file)
                    request.uri = uri
                    TakePicture().createIntent(app, uri).apply {
                        clipData = ClipData.newRawUri("capture", uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    }
                } else {
                    val media = PickVisualMediaRequest(PickVisualMedia.ImageOnly)
                    val select = if (remaining == 1) PickVisualMedia().createIntent(app, media)
                    else PickMultipleVisualMedia(remaining).createIntent(app, media)
                    select.apply { putExtra(Intent.EXTRA_LOCAL_ONLY, true) }
                }
                pending = request
                start(intent)
                started = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: ActivityNotFoundException) {
                message(if (camera) "未找到可用相机，请从相册选择" else "未找到可用的图片选择器")
            } catch (_: Exception) {
                message("无法打开相机或相册，请检查可用空间和系统设置")
            } finally {
                if (!started) {
                    pending = null
                    finish(request)
                }
            }
        }
    }

    fun result(code: Int, data: Intent?) {
        val request = pending ?: return
        pending = null
        if (code != Activity.RESULT_OK) {
            finish(request)
            return
        }
        scope.launch {
            try {
                val uris = request.uri?.let { listOf(it) } ?: PickMultipleVisualMedia(MAX_VISIT_PHOTOS).parseResult(code, data)
                // Older document pickers may ignore the requested maximum. Never decode surplus items.
                val accepted = uris.take(MAX_VISIT_PHOTOS - request.before.size)
                val added = withContext(Dispatchers.IO) {
                    accepted.mapNotNull { uri ->
                        ensureActive()
                        try { preparePhoto(app.contentResolver, uri) }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { null }
                    }
                }
                if (added.isNotEmpty()) edited = request.before + added
                when {
                    added.isEmpty() -> message("图片读取失败，请选择本机可用的图片重试")
                    added.size < accepted.size -> message("已添加 ${added.size} 张，部分图片无法读取")
                    accepted.size < uris.size -> message("每次进店最多添加 $MAX_VISIT_PHOTOS 张图片，已忽略超出部分")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                message("无法添加图片，请重试")
            } finally {
                finish(request)
            }
        }
    }

    private fun finish(request: Request) {
        request.file?.let { app.discardCapture(it, request.uri) }
        busy = false
    }

    fun discard() {
        pending?.let(::finish)
        pending = null
        edited = null
    }
}
