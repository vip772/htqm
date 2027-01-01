@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.hongtai.qimao.ui

import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.hongtai.qimao.R
import com.hongtai.qimao.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val tile = RoundedCornerShape(12.dp)
private val decoding = Dispatchers.IO.limitedParallelism(2)

@Composable internal fun EditVisitPhotos(images: List<VisitPhoto>, start: (Intent) -> Unit) {
    val vm = LocalLedger.current
    val focus = LocalFocusManager.current
    var picking by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Int?>(null) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("图片附件", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Hint("${images.size}/$MAX_VISIT_PHOTOS")
    }
    val cells = (images.size + 1).coerceAtMost(MAX_VISIT_PHOTOS)
    repeat((cells + 2) / 3) { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(3) { col ->
                val index = row * 3 + col
                val bounds = Modifier.weight(1f).aspectRatio(1f)
                when {
                    index < images.size -> Box(bounds) {
                        PhotoTile(images[index], index, Modifier.fillMaxSize()) { preview = index }
                        FilledIconButton(
                            onClick = { vm.photos.remove(images, index) }, enabled = !vm.busy,
                            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(32.dp).testTag("remove-photo-$index"),
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = Color.Black.copy(alpha = .62f), contentColor = Color.White)
                        ) { Icon(Icons.Default.Close, "移除第 ${index + 1} 张图片", Modifier.size(18.dp)) }
                    }
                    index == images.size -> OutlinedCard(
                        onClick = { focus.clearFocus(); picking = true }, enabled = !vm.busy,
                        modifier = bounds.testTag("add-photo"), shape = tile
                    ) {
                        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.Add, null, tint = MaterialTheme.colorScheme.primary)
                            Text("添加图片", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    else -> Spacer(bounds)
                }
            }
        }
    }
    if (picking) ModalBottomSheet(onDismissRequest = { picking = false }) {
        fun choose(camera: Boolean) {
            picking = false
            if (!vm.busy) vm.photos.choose(images, camera, start)
        }
        PhotoAction("拍摄照片", R.drawable.ic_photo_capture, "camera") { choose(true) }
        PhotoAction("从相册选择", R.drawable.ic_photo_album, "gallery") { choose(false) }
        TextButton(onClick = { picking = false }, Modifier.fillMaxWidth().padding(bottom = 12.dp)) { Text("取消") }
    }
    preview?.let { if (it in images.indices) Preview(images, it) { preview = null } }
}

@Composable private fun PhotoAction(text: String, icon: Int, tag: String, action: () -> Unit) {
    ListItem(
        headlineContent = { Text(text) },
        leadingContent = { Icon(painterResource(icon), null, tint = MaterialTheme.colorScheme.primary) },
        modifier = Modifier.fillMaxWidth().testTag(tag).clickable(onClick = action),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
    )
}

@Composable internal fun VisitThumbnails(visit: Visit, compact: Boolean = false) {
    if (visit.photoCount == 0) return
    val images = remember(visit.id, visit.photoCount) { visit.photos() }
    var preview by remember(visit.id) { mutableStateOf<Int?>(null) }
    LazyRow(Modifier.fillMaxWidth().testTag("visit-photos-${visit.id}"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(images.size) { index ->
            PhotoTile(images[index], index, Modifier.size(if (compact) 56.dp else 82.dp)) { preview = index }
        }
    }
    preview?.let { if (it in images.indices) Preview(images, it) { preview = null } }
}

@Composable private fun PhotoTile(photo: VisitPhoto, index: Int, modifier: Modifier, open: () -> Unit) {
    Box(modifier.clip(tile).background(MaterialTheme.colorScheme.surfaceContainerHigh)
        .testTag("photo-$index").clickable(onClickLabel = "查看第 ${index + 1} 张图片", onClick = open),
        contentAlignment = Alignment.Center) {
        PhotoContent(photo, full = false)
    }
}

@Composable private fun Preview(images: List<VisitPhoto>, initial: Int, close: () -> Unit) {
    val pager = rememberPagerState(initialPage = initial) { images.size }
    Dialog(onDismissRequest = close, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false
    )) {
        Box(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding().testTag("photo-viewer")) {
            HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { index ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    PhotoContent(images[index], full = true)
                }
            }
            Row(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = .4f)),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = close, modifier = Modifier.testTag("close-photo")) {
                    Icon(Icons.Default.Close, "关闭预览", tint = Color.White)
                }
                Text("${pager.currentPage + 1} / ${images.size}", color = Color.White)
            }
        }
    }
}

@Composable private fun PhotoContent(photo: VisitPhoto, full: Boolean) {
    val db = LocalLedger.current.db
    var image by remember(photo, full) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(photo, full) { mutableStateOf(false) }
    LaunchedEffect(photo, full) {
        try {
            image = withContext(decoding) {
                val bytes = db.photoBytes(photo, full)
                checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)).asImageBitmap()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    val bitmap = image
    when {
        failed -> Text("图片不可用", color = if (full) Color.White else MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.labelSmall)
        bitmap != null -> if (full) Zoomable(bitmap) else Image(bitmap, "进店图片", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        full -> CircularProgressIndicator(color = Color.White)
    }
}

@Composable private fun Zoomable(image: ImageBitmap) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    var scale by remember(image, size) { mutableFloatStateOf(1f) }
    var offset by remember(image, size) { mutableStateOf(Offset.Zero) }
    val transform = rememberTransformableState { zoom, pan, _ ->
        val next = (scale * zoom).coerceIn(1f, 5f)
        val fit = minOf(size.width.toFloat() / image.width, size.height.toFloat() / image.height)
        val maxX = (image.width * fit * next - size.width).coerceAtLeast(0f) / 2f
        val maxY = (image.height * fit * next - size.height).coerceAtLeast(0f) / 2f
        val moved = offset * (next / scale) + pan
        offset = Offset(moved.x.coerceIn(-maxX, maxX), moved.y.coerceIn(-maxY, maxY))
        scale = next
    }
    // At normal scale one-finger drags belong to the pager, not the image.
    Box(Modifier.fillMaxSize().onSizeChanged { size = it }
        .transformable(state = transform, canPan = { scale > 1f })
        .pointerInput(image, size) {
            detectTapGestures(onDoubleTap = {
                offset = Offset.Zero
                scale = if (scale > 1f) 1f else 2.5f
            })
        }) {
        Image(image, "进店图片大图", Modifier.fillMaxSize().graphicsLayer {
            scaleX = scale
            scaleY = scale
            translationX = offset.x
            translationY = offset.y
        }, contentScale = ContentScale.Fit)
    }
}
