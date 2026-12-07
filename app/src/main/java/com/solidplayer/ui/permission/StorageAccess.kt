package com.solidplayer.ui.permission

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.solidplayer.R

/**
 * 媒体库需要的存储权限判定。
 *
 * - **API 30+**：`MANAGE_EXTERNAL_STORAGE`（「所有文件访问」）。这是唯一能让 `java.io.File`
 *   读到共享目录的权限 —— targetSdk 远高于 30，分区存储是强制的，
 *   给 `READ_EXTERNAL_STORAGE` 也读不到目录树。
 * - **API ≤ 29**：`READ_EXTERNAL_STORAGE` 运行时权限。
 *
 * 该权限**无法在应用内弹窗申请**，只能把用户送到系统设置页（图三那个界面）手动打开，
 * 回来后在 `ON_RESUME` 重新判定。
 */
object StorageAccess {

    /** 权限是否已就绪。 */
    fun granted(context: Context): Boolean = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> allFilesGranted()
        else -> readPermissionGranted(context)
    }

    /** 是否走「所有文件访问」这套（决定提示文案与跳转目标）。 */
    fun usesAllFilesAccess(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    private fun allFilesGranted(): Boolean =
        runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)

    private fun readPermissionGranted(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * API ≤ 29 需要在应用内申请的权限。
     *
     * Android 9（API 28）及以下删文件还走 `java.io.File`，光有 READ 删不掉，必须一起要 WRITE；
     * Android 10 起 WRITE 已无意义（分区存储 + MediaStore），只申请 READ 即可。
     */
    fun legacyPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            )
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }

    /** 跳到系统的「所有文件访问」授权页，优先直接落到本应用的条目上。 */
    fun allFilesSettingsIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        )
}

/**
 * 没权限就挡住内容，显示图三同款的授权引导页。
 *
 * 关键在于**回到前台要重新判定**：用户在系统设置里打开开关后返回，
 * 没有任何回调会通知我们，只能靠生命周期事件。
 */
@Composable
fun StorageAccessGate(content: @Composable () -> Unit) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(StorageAccess.granted(context)) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) granted = StorageAccess.granted(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 用「多权限」契约而不是单个：API ≤ 28 要同时申请 READ + WRITE（见 legacyPermissions）。
    val readPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted = StorageAccess.granted(context) }

    if (granted) {
        content()
        return
    }

    StorageAccessScreen(
        allFilesAccess = StorageAccess.usesAllFilesAccess(),
        onGrant = {
            if (StorageAccess.usesAllFilesAccess()) {
                val direct = context.let(StorageAccess::allFilesSettingsIntent)
                runCatching { context.startActivity(direct) }.onFailure {
                    // 个别 ROM 没有「按包名直达」的入口，退回权限总列表页
                    runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                }
            } else {
                readPermissionLauncher.launch(StorageAccess.legacyPermissions())
            }
        },
    )
}

/**
 * 授权引导页：图标 + 标题 + 说明 + 主按钮。
 *
 * 早先是一张「标题 + 开关」的卡片。那个开关**永远是关的、点了也不会变** ——
 * 它只是借了开关的样子骗用户去点整张卡片，是个误导性控件。M3 的做法是：
 * 唯一的动作就是底部那个主按钮，说明文字只负责把「为什么需要、我们不会做什么」讲清楚。
 *
 * 仍然不走 Scaffold（这是唯一一个全屏页，edge-to-edge 下没人替它躲系统栏，自己让开）。
 */
@Composable
private fun StorageAccessScreen(allFilesAccess: Boolean, onGrant: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(horizontal = 24.dp, vertical = 24.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(72.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (allFilesAccess) {
                        Icons.Filled.FolderOpen
                    } else {
                        Icons.Filled.VideoLibrary
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(36.dp),
                )
            }
        }

        Spacer(modifier = Modifier.size(24.dp))

        Text(
            text = if (allFilesAccess) {
                stringResource(R.string.permission_title_all_files)
            } else {
                stringResource(R.string.permission_title_storage)
            },
            style = MaterialTheme.typography.headlineSmall,
        )

        Spacer(modifier = Modifier.size(12.dp))

        Text(
            text = if (allFilesAccess) {
                stringResource(R.string.permission_desc_all_files)
            } else {
                stringResource(R.string.permission_desc_storage)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.size(16.dp))

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PermissionPoint(
                icon = Icons.Filled.Check,
                tint = MaterialTheme.colorScheme.primary,
                text = if (allFilesAccess) {
                    stringResource(R.string.permission_point_all_files_usage)
                } else {
                    stringResource(R.string.permission_point_storage_usage)
                },
            )
            PermissionPoint(
                icon = Icons.Filled.Close,
                tint = MaterialTheme.colorScheme.error,
                text = stringResource(R.string.permission_point_no_upload),
            )
        }

        Spacer(modifier = Modifier.weight(1f))

        Button(
            onClick = onGrant,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                if (allFilesAccess) {
                    stringResource(R.string.permission_action_open_settings)
                } else {
                    stringResource(R.string.permission_action_grant)
                },
            )
        }

        Spacer(modifier = Modifier.size(8.dp))

        Text(
            text = stringResource(R.string.permission_footer_auto_refresh),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
        )
    }
}

/** 说明里的一条要点：图标 + 一句话。 */
@Composable
private fun PermissionPoint(icon: ImageVector, tint: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.size(12.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
