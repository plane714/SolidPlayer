package com.solidplayer.ui.player

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.solidplayer.R
import com.solidplayer.ui.theme.ExpressiveTheme

/**
 * 横屏播放界面右侧的截图控件：右侧为圆形截图按钮，截图成功后在其左侧展开缩略图。
 */
@Composable
internal fun PlayerScreenshotControl(
    latestScreenshot: PlayerScreenshotRecord?,
    canCapture: Boolean,
    capturing: Boolean,
    onCapture: () -> Unit,
    onOpenPreview: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val motion = ExpressiveTheme.motion
    var cachedScreenshot by remember { mutableStateOf<PlayerScreenshotRecord?>(null) }
    val currentLatestScreenshot by rememberUpdatedState(latestScreenshot)
    SideEffect {
        if (latestScreenshot != null) {
            cachedScreenshot = latestScreenshot
        }
    }
    val displayedScreenshot = latestScreenshot ?: cachedScreenshot

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AnimatedVisibility(
            visible = latestScreenshot != null,
            enter = fadeIn(animationSpec = motion.defaultEffectsSpec()) +
                scaleIn(initialScale = 0.85f, animationSpec = motion.fastSpatialSpec()),
            exit = fadeOut(animationSpec = motion.fastEffectsSpec()) +
                scaleOut(targetScale = 0.85f, animationSpec = motion.fastEffectsSpec()),
        ) {
            displayedScreenshot?.let { shot ->
                DisposableEffect(Unit) {
                    onDispose {
                        if (currentLatestScreenshot == null) {
                            cachedScreenshot = null
                        }
                    }
                }
                ScreenshotThumbnailButton(
                    thumbnail = shot.thumbnail,
                    enabled = latestScreenshot != null,
                    onClick = onOpenPreview,
                )
            }
        }

        Surface(
            onClick = onCapture,
            enabled = canCapture && !capturing,
            shape = ExpressiveTheme.shapes.full,
            color = Color(0x99000000),
            border = BorderStroke(
                width = 1.dp,
                color = Color.White.copy(alpha = if (canCapture) 0.24f else 0.10f),
            ),
            modifier = Modifier.size(48.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (capturing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = Color.White,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.PhotoCamera,
                        contentDescription = stringResource(R.string.player_cd_screenshot),
                        tint = if (canCapture) Color.White else Color(0x59FFFFFF),
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ScreenshotThumbnailButton(
    thumbnail: Bitmap,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        color = Color(0xCC000000),
        border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.85f)),
        modifier = Modifier.size(width = 80.dp, height = 48.dp),
    ) {
        Image(
            bitmap = thumbnail.asImageBitmap(),
            contentDescription = stringResource(R.string.player_cd_screenshot_thumbnail),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/**
 * 全屏截图大图预览与分享 / 删除操作浮层。
 */
@Composable
internal fun ScreenshotPreviewOverlay(
    record: PlayerScreenshotRecord,
    deleting: Boolean,
    onDismiss: () -> Unit,
    onShare: () -> Unit,
    onConfirmDelete: () -> Unit,
    onLoadFailed: () -> Unit,
) {
    val context = LocalContext.current
    var fullBitmap by remember(record.contentUri, record.createdAtMs) {
        mutableStateOf<Bitmap?>(null)
    }
    var loadCompleted by remember(record.contentUri, record.createdAtMs) {
        mutableStateOf(false)
    }
    var showDeleteConfirm by remember(record.contentUri) { mutableStateOf(false) }

    LaunchedEffect(record.contentUri, record.createdAtMs) {
        loadCompleted = false
        val loaded = loadScreenshotPreviewBitmap(context, record)
        fullBitmap = loaded
        loadCompleted = true
        if (loaded == null) {
            onLoadFailed()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
    ) {
        val displayBitmap = fullBitmap ?: record.thumbnail
        Image(
            bitmap = displayBitmap.asImageBitmap(),
            contentDescription = record.displayName,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.displayCutout)
                .padding(horizontal = 16.dp, vertical = 68.dp),
        )

        if (!loadCompleted) {
            CircularProgressIndicator(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(36.dp),
                color = Color.White,
                trackColor = Color.Transparent,
            )
        }

        // 顶栏：返回与文件名
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                .windowInsetsPadding(WindowInsets.displayCutout)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.common_cd_back),
                    tint = Color.White,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = record.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // 底栏：分享与删除
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                .windowInsetsPadding(WindowInsets.displayCutout)
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalButton(
                onClick = onShare,
                enabled = !deleting,
                shape = ExpressiveTheme.shapes.full,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Share,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.player_screenshot_share),
                    style = ExpressiveTheme.typography.labelLargeEmphasized,
                )
            }

            FilledTonalButton(
                onClick = { showDeleteConfirm = true },
                enabled = !deleting,
                shape = ExpressiveTheme.shapes.full,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                if (deleting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.Delete,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.player_screenshot_delete),
                    style = ExpressiveTheme.typography.labelLargeEmphasized,
                )
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(stringResource(R.string.player_screenshot_delete_title)) },
            text = { Text(stringResource(R.string.player_screenshot_delete_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onConfirmDelete()
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text(stringResource(R.string.player_screenshot_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}
