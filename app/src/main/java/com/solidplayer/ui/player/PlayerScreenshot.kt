package com.solidplayer.ui.player

import android.app.RecoverableSecurityException
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentSender
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.runtime.Stable
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.core.graphics.withSave
import androidx.core.graphics.withTranslation
import androidx.core.view.isVisible
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.SubtitleView
import com.solidplayer.R
import com.solidplayer.core.danmaku.render.DanmakuView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** 已保存到系统相册（`Pictures/SolidPlayer`）的单张截图元数据与缩略图。 */
data class PlayerScreenshotRecord(
    val contentUri: Uri,
    val displayName: String,
    val filePath: String?,
    val thumbnail: Bitmap,
    val width: Int,
    val height: Int,
    val createdAtMs: Long,
)

sealed interface ScreenshotCaptureResult {
    data class Saved(val record: PlayerScreenshotRecord) : ScreenshotCaptureResult
    data object NotReady : ScreenshotCaptureResult
    data object Failed : ScreenshotCaptureResult
}

sealed interface ScreenshotDeleteResult {
    data object Deleted : ScreenshotDeleteResult
    data class RequiresConfirmation(val intentSender: IntentSender) : ScreenshotDeleteResult
    data object Failed : ScreenshotDeleteResult
}

/** 截图文件命名与相册路径规则（纯 JVM 可测）。 */
internal object ScreenshotFileNaming {

    const val PICTURES_SUBDIR = "SolidPlayer"
    const val RELATIVE_PICTURES_PATH = "Pictures/$PICTURES_SUBDIR"
    const val MIME_TYPE_PNG = "image/png"
    private const val DEFAULT_BASE_NAME = "SolidPlayer"
    private const val MAX_TITLE_CHARS = 40

    private val VIDEO_EXTENSIONS = setOf(
        "mkv", "mp4", "mov", "avi", "wmv", "flv", "webm", "m4v", "ts", "m2ts", "rmvb", "3gp", "mpg", "mpeg",
    )

    private val ILLEGAL_CHARS = Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]")
    private val COLLAPSE_SEPARATORS = Regex("[\\s_]+")

    fun sanitizeBaseName(videoTitle: String?): String {
        val raw = videoTitle?.trim().orEmpty()
        if (raw.isEmpty()) return DEFAULT_BASE_NAME
        val dotIndex = raw.lastIndexOf('.')
        val withoutExt = if (dotIndex > 0) {
            val ext = raw.substring(dotIndex + 1).lowercase(Locale.US)
            if (ext in VIDEO_EXTENSIONS) raw.substring(0, dotIndex) else raw
        } else {
            raw
        }
        val cleaned = withoutExt
            .replace(ILLEGAL_CHARS, "_")
            .replace(COLLAPSE_SEPARATORS, "_")
            .trim('_', '.', ' ')
        if (cleaned.isEmpty()) return DEFAULT_BASE_NAME
        if (cleaned.length <= MAX_TITLE_CHARS) return cleaned
        var end = MAX_TITLE_CHARS
        if (end > 0 && Character.isHighSurrogate(cleaned[end - 1])) {
            end--
        }
        return cleaned.substring(0, end).trimEnd('_', '.', ' ').ifEmpty { DEFAULT_BASE_NAME }
    }

    fun buildFileName(
        videoTitle: String?,
        timestampMs: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        val base = sanitizeBaseName(videoTitle)
        val formatter = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).apply {
            this.timeZone = timeZone
        }
        val stamp = formatter.format(Date(timestampMs))
        return "${base}_$stamp.png"
    }
}

/** 截图缩略图与预览图尺寸计算（纯 JVM 可测）。 */
internal object ScreenshotImageMath {

    const val DEFAULT_THUMB_MAX_EDGE_PX = 256
    const val DEFAULT_PREVIEW_MAX_EDGE_PX = 2560

    fun computeThumbnailSize(
        sourceWidth: Int,
        sourceHeight: Int,
        maxEdgePx: Int = DEFAULT_THUMB_MAX_EDGE_PX,
    ): Pair<Int, Int> {
        val safeW = sourceWidth.coerceAtLeast(1)
        val safeH = sourceHeight.coerceAtLeast(1)
        val safeMax = maxEdgePx.coerceAtLeast(1)
        val longest = max(safeW, safeH)
        if (longest <= safeMax) return safeW to safeH
        val scale = safeMax.toFloat() / longest.toFloat()
        val targetW = (safeW * scale).roundToInt().coerceAtLeast(1)
        val targetH = (safeH * scale).roundToInt().coerceAtLeast(1)
        return targetW to targetH
    }

    fun computeInSampleSize(
        rawWidth: Int,
        rawHeight: Int,
        maxEdgePx: Int = DEFAULT_PREVIEW_MAX_EDGE_PX,
    ): Int {
        if (rawWidth <= 0 || rawHeight <= 0 || maxEdgePx <= 0) return 1
        var sample = 1
        var longest = max(rawWidth, rawHeight)
        while (longest / 2 >= maxEdgePx) {
            sample *= 2
            longest /= 2
        }
        return sample
    }

    fun computeDanmakuCaptureOffset(
        surfaceLeftInContainer: Int,
        surfaceTopInContainer: Int,
    ): Pair<Float, Float> {
        val dx = if (surfaceLeftInContainer == 0) 0f else -surfaceLeftInContainer.toFloat()
        val dy = if (surfaceTopInContainer == 0) 0f else -surfaceTopInContainer.toFloat()
        return dx to dy
    }
}

/** 未点击缩略图时的自动隐藏延时（ms）。 */
internal const val SCREENSHOT_THUMBNAIL_AUTO_HIDE_MS = 3_000L

/** 播放页右侧截图控件的显示门控（纯 JVM 可测：只在横屏且控制层可见、未被面板/预览遮挡时展示）。 */
internal fun shouldShowScreenshotControl(
    isLandscape: Boolean,
    controlsVisible: Boolean,
    showSettings: Boolean,
    previewOpen: Boolean,
): Boolean = isLandscape && controlsVisible && !showSettings && !previewOpen

/** 截图缩略图自动隐藏计时门控（纯 JVM 可测：仅在存在缩略图且未进入大图预览时计时）。 */
internal fun shouldAutoHideScreenshotThumbnail(
    hasThumbnail: Boolean,
    previewOpen: Boolean,
): Boolean = hasThumbnail && !previewOpen

/** 从大图预览返回时，判断是否应清除当前缩略图（纯 JVM 可测）。 */
internal fun shouldClearScreenshotThumbnailOnPreviewDismiss(
    latestKey: Any?,
    dismissedKey: Any?,
): Boolean = latestKey != null && latestKey == dismissedKey

/**
 * 持有播放界面截图所需的视图句柄与视频画框坐标。
 *
 * 由 [VideoSurface] 绑定，避免截图时把上层播放控件一并拍进去，
 * 同时确保普通字幕、libass ASS 字幕与弹幕精确对齐视频画面。
 */
@OptIn(UnstableApi::class)
@Stable
internal class VideoFrameCaptureHost {
    var rootHostView: View? = null
    var subtitleView: SubtitleView? = null
    var assOverlayView: View? = null
    var danmakuView: DanmakuView? = null
    var surfaceWidth: Int = 0
    var surfaceHeight: Int = 0
    var surfaceOffsetX: Int = 0
    var surfaceOffsetY: Int = 0

    fun findActiveSurfaceView(): SurfaceView? {
        val root = rootHostView ?: return null
        val candidates = ArrayList<SurfaceView>(1)
        collectSurfaceViews(root, candidates)
        val valid = candidates.filter { view ->
            view.isAttachedToWindow &&
                view.isVisible &&
                view.width > 0 &&
                view.height > 0 &&
                view.holder.surface?.isValid == true
        }
        if (valid.isEmpty()) return null
        if (surfaceWidth > 0 && surfaceHeight > 0) {
            valid.firstOrNull { view ->
                abs(view.width - surfaceWidth) <= 2 && abs(view.height - surfaceHeight) <= 2
            }?.let { return it }
        }
        return valid.first()
    }

    private fun collectSurfaceViews(view: View, out: MutableList<SurfaceView>) {
        if (view is SurfaceView) {
            out += view
            return
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                collectSurfaceViews(view.getChildAt(i), out)
            }
        }
    }
}

/**
 * 截取当前播放帧（视频 SurfaceView + 普通/ASS 字幕 + 弹幕），保存到 `Pictures/SolidPlayer`。
 */
@OptIn(UnstableApi::class)
internal suspend fun captureAndSavePlayerScreenshot(
    context: Context,
    host: VideoFrameCaptureHost,
    videoTitle: String?,
): ScreenshotCaptureResult {
    val captureResult = withContext(Dispatchers.Main.immediate) {
        val surfaceView = host.findActiveSurfaceView()
            ?: return@withContext ScreenshotCaptureAttempt.NotReady
        val width = surfaceView.width
        val height = surfaceView.height
        if (width <= 0 || height <= 0) {
            return@withContext ScreenshotCaptureAttempt.NotReady
        }
        val bitmap = captureSurfaceWithOverlays(
            surfaceView = surfaceView,
            host = host,
            width = width,
            height = height,
        )
        if (bitmap == null) {
            ScreenshotCaptureAttempt.Failed
        } else {
            ScreenshotCaptureAttempt.Captured(bitmap)
        }
    }
    val capturedBitmap = when (captureResult) {
        ScreenshotCaptureAttempt.NotReady -> return ScreenshotCaptureResult.NotReady
        ScreenshotCaptureAttempt.Failed -> return ScreenshotCaptureResult.Failed
        is ScreenshotCaptureAttempt.Captured -> captureResult.bitmap
    }

    val saved = withContext(Dispatchers.IO) {
        try {
            saveBitmapToPictures(
                context = context.applicationContext,
                bitmap = capturedBitmap,
                videoTitle = videoTitle,
            )
        } finally {
            capturedBitmap.recycle()
        }
    }
    return if (saved != null) {
        ScreenshotCaptureResult.Saved(saved)
    } else {
        ScreenshotCaptureResult.Failed
    }
}

private sealed interface ScreenshotCaptureAttempt {
    data class Captured(val bitmap: Bitmap) : ScreenshotCaptureAttempt
    data object NotReady : ScreenshotCaptureAttempt
    data object Failed : ScreenshotCaptureAttempt
}

@OptIn(UnstableApi::class)
private suspend fun captureSurfaceWithOverlays(
    surfaceView: SurfaceView,
    host: VideoFrameCaptureHost,
    width: Int,
    height: Int,
): Bitmap? = suspendCancellableCoroutine { cont ->
    val bitmap = createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val listener = PixelCopy.OnPixelCopyFinishedListener { copyResult ->
        if (copyResult == PixelCopy.SUCCESS) {
            runCatching {
                drawOverlaysOntoBitmap(bitmap, host, width, height)
            }.onSuccess {
                if (cont.isActive) {
                    cont.resume(bitmap)
                } else {
                    bitmap.recycle()
                }
            }.onFailure {
                bitmap.recycle()
                if (cont.isActive) cont.resume(null)
            }
        } else {
            bitmap.recycle()
            if (cont.isActive) cont.resume(null)
        }
    }
    try {
        PixelCopy.request(surfaceView, bitmap, listener, Handler(Looper.getMainLooper()))
    } catch (_: IllegalArgumentException) {
        bitmap.recycle()
        if (cont.isActive) cont.resume(null)
    }
}

@OptIn(UnstableApi::class)
private fun drawOverlaysOntoBitmap(
    bitmap: Bitmap,
    host: VideoFrameCaptureHost,
    targetWidth: Int,
    targetHeight: Int,
) {
    val canvas = Canvas(bitmap)

    host.subtitleView?.let { view ->
        if (view.isVisible && view.width > 0 && view.height > 0) {
            drawViewScaled(canvas, view, targetWidth, targetHeight)
        }
    }

    host.assOverlayView?.let { view ->
        if (view.isVisible && view.width > 0 && view.height > 0) {
            drawViewScaled(canvas, view, targetWidth, targetHeight)
        }
    }

    host.danmakuView?.let { view ->
        if (view.isVisible && view.width > 0 && view.height > 0) {
            val (offsetX, offsetY) = ScreenshotImageMath.computeDanmakuCaptureOffset(
                surfaceLeftInContainer = host.surfaceOffsetX,
                surfaceTopInContainer = host.surfaceOffsetY,
            )
            canvas.withTranslation(x = offsetX, y = offsetY) {
                view.draw(this)
            }
        }
    }
}

private fun drawViewScaled(
    canvas: Canvas,
    view: View,
    targetWidth: Int,
    targetHeight: Int,
) {
    canvas.withSave {
        if (view.width != targetWidth || view.height != targetHeight) {
            scale(
                targetWidth.toFloat() / view.width.toFloat(),
                targetHeight.toFloat() / view.height.toFloat(),
            )
        }
        view.draw(this)
    }
}

private suspend fun saveBitmapToPictures(
    context: Context,
    bitmap: Bitmap,
    videoTitle: String?,
): PlayerScreenshotRecord? {
    val nowMs = System.currentTimeMillis()
    val fileName = ScreenshotFileNaming.buildFileName(videoTitle, nowMs)
    val (thumbW, thumbH) = ScreenshotImageMath.computeThumbnailSize(bitmap.width, bitmap.height)
    val thumbnail = bitmap.scale(thumbW, thumbH)

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, ScreenshotFileNaming.MIME_TYPE_PNG)
            put(MediaStore.Images.Media.RELATIVE_PATH, ScreenshotFileNaming.RELATIVE_PICTURES_PATH)
            put(MediaStore.Images.Media.DATE_TAKEN, nowMs)
            put(MediaStore.Images.Media.WIDTH, bitmap.width)
            put(MediaStore.Images.Media.HEIGHT, bitmap.height)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = runCatching { resolver.insert(collection, values) }.getOrNull()
        if (uri == null) {
            thumbnail.recycle()
            return null
        }
        return try {
            resolver.openOutputStream(uri)?.use { out ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
            } ?: error("Cannot open output stream for $uri")
            val publishValues = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            resolver.update(uri, publishValues, null, null)
            PlayerScreenshotRecord(
                contentUri = uri,
                displayName = fileName,
                filePath = null,
                thumbnail = thumbnail,
                width = bitmap.width,
                height = bitmap.height,
                createdAtMs = nowMs,
            )
        } catch (_: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            thumbnail.recycle()
            null
        }
    }

    @Suppress("DEPRECATION")
    val picturesRoot = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
    val targetDir = File(picturesRoot, ScreenshotFileNaming.PICTURES_SUBDIR)
    if (!targetDir.exists() && !targetDir.mkdirs()) {
        thumbnail.recycle()
        return null
    }
    val outFile = File(targetDir, fileName)
    try {
        FileOutputStream(outFile).use { out ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
        }
    } catch (_: Throwable) {
        runCatching { outFile.delete() }
        thumbnail.recycle()
        return null
    }

    val scannedUri = scanFileIntoMediaStore(context, outFile, ScreenshotFileNaming.MIME_TYPE_PNG)
    val shareUri = scannedUri ?: runCatching {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
    }.getOrNull()
    if (shareUri == null) {
        thumbnail.recycle()
        return null
    }

    return PlayerScreenshotRecord(
        contentUri = shareUri,
        displayName = fileName,
        filePath = outFile.absolutePath,
        thumbnail = thumbnail,
        width = bitmap.width,
        height = bitmap.height,
        createdAtMs = nowMs,
    )
}

private suspend fun scanFileIntoMediaStore(
    context: Context,
    file: File,
    mimeType: String,
): Uri? = withTimeoutOrNull(2_000L) {
    suspendCancellableCoroutine { cont ->
        MediaScannerConnection.scanFile(
            context,
            arrayOf(file.absolutePath),
            arrayOf(mimeType),
        ) { _, uri ->
            if (cont.isActive) cont.resume(uri)
        }
    }
}

/** 从相册记录中按显示上限安全解码大图用于预览（避免超大图触发 Canvas 纹理上限）。 */
internal suspend fun loadScreenshotPreviewBitmap(
    context: Context,
    record: PlayerScreenshotRecord,
    maxEdgePx: Int = ScreenshotImageMath.DEFAULT_PREVIEW_MAX_EDGE_PX,
): Bitmap? = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching {
        resolver.openInputStream(record.contentUri)?.use { input ->
            BitmapFactory.decodeStream(input, null, bounds)
        }
    }
    val useFileFallback = bounds.outWidth <= 0 &&
        record.filePath?.let { File(it).isFile } == true

    if (useFileFallback) {
        BitmapFactory.decodeFile(record.filePath, bounds)
    }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

    val decodeOpts = BitmapFactory.Options().apply {
        inSampleSize = ScreenshotImageMath.computeInSampleSize(
            rawWidth = bounds.outWidth,
            rawHeight = bounds.outHeight,
            maxEdgePx = maxEdgePx,
        )
    }
    if (useFileFallback) {
        runCatching { BitmapFactory.decodeFile(record.filePath, decodeOpts) }.getOrNull()
    } else {
        runCatching {
            resolver.openInputStream(record.contentUri)?.use { input ->
                BitmapFactory.decodeStream(input, null, decodeOpts)
            }
        }.getOrNull()
    }
}

/** 调用系统分享面板分享当前截图。 */
internal fun shareScreenshot(context: Context, record: PlayerScreenshotRecord): Boolean {
    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        type = ScreenshotFileNaming.MIME_TYPE_PNG
        putExtra(Intent.EXTRA_STREAM, record.contentUri)
        clipData = ClipData.newRawUri(record.displayName, record.contentUri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val chooser = Intent.createChooser(
        shareIntent,
        context.getString(R.string.player_screenshot_share_chooser),
    )
    if (!context.hasActivityContext()) {
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return runCatching {
        context.startActivity(chooser)
        true
    }.getOrDefault(false)
}

private fun Context.hasActivityContext(): Boolean {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is android.app.Activity) return true
        current = current.baseContext
    }
    return false
}

/**
 * 从手机相册（`Pictures/SolidPlayer`）删除截图。
 *
 * 本应用自己插入 MediaStore 的图片可直接通过 `ContentResolver.delete` 移除；
 * 若个别系统版本或所有权变更触发权限拦截，则在 Android 10+ 上回传系统确认 `IntentSender`。
 */
internal suspend fun deleteScreenshot(
    context: Context,
    record: PlayerScreenshotRecord,
): ScreenshotDeleteResult = withContext(Dispatchers.IO) {
    val fileProviderAuthority = "${context.packageName}.fileprovider"
    if (record.contentUri.authority == fileProviderAuthority) {
        val path = record.filePath ?: return@withContext ScreenshotDeleteResult.Failed
        val file = File(path)
        return@withContext if (!file.exists() || runCatching { file.delete() }.getOrDefault(false)) {
            ScreenshotDeleteResult.Deleted
        } else {
            ScreenshotDeleteResult.Failed
        }
    }

    val resolver = context.contentResolver
    try {
        val removed = resolver.delete(record.contentUri, null, null)
        if (removed > 0) {
            record.filePath?.let { path ->
                runCatching {
                    val file = File(path)
                    if (file.exists()) file.delete()
                }
            }
            return@withContext ScreenshotDeleteResult.Deleted
        }
        // 已在系统相册中被删掉的情况：流打不开说明条目已消失，视为删除完成
        val stillExists = try {
            resolver.openInputStream(record.contentUri)?.use { true } ?: false
        } catch (_: FileNotFoundException) {
            false
        } catch (_: Exception) {
            true
        }
        if (!stillExists) return@withContext ScreenshotDeleteResult.Deleted
    } catch (security: SecurityException) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val sender = runCatching {
                MediaStore.createDeleteRequest(resolver, listOf(record.contentUri)).intentSender
            }.getOrNull()
            if (sender != null) {
                return@withContext ScreenshotDeleteResult.RequiresConfirmation(sender)
            }
        } else if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q &&
            security is RecoverableSecurityException
        ) {
            return@withContext ScreenshotDeleteResult.RequiresConfirmation(
                security.userAction.actionIntent.intentSender,
            )
        }
    } catch (_: Throwable) {
        // Fall through to file fallback / failure
    }

    val path = record.filePath
    if (path != null) {
        val file = File(path)
        if (!file.exists() || runCatching { file.delete() }.getOrDefault(false)) {
            return@withContext ScreenshotDeleteResult.Deleted
        }
    }
    ScreenshotDeleteResult.Failed
}
