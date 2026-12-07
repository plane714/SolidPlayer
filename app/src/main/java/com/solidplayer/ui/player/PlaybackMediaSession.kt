package com.solidplayer.ui.player

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaStyleNotificationHelper
import com.solidplayer.MainActivity
import com.solidplayer.R
import androidx.media3.session.R as Media3R

/**
 * 播放页的**媒体会话 + 系统媒体通知**（文档 §33）。
 *
 * ## 为什么需要它
 *
 * 光有一个在播的 `ExoPlayer`，系统是**不知道**「有东西正在播」的 —— 控制中心 / 通知栏里
 * 那块媒体控件（播放 / 暂停 / 快进快退 / 进度）由两部分共同驱动：
 *
 * 1. **MediaSession**：把播放状态、进度、元数据（标题）报给系统，是控件的数据来源；
 * 2. **一条带 MediaStyle 的通知**：Android 13+ 的媒体控件是「媒体通知」的一种呈现，
 *    只建会话不弹通知，系统界面不会为它单独画一块控件。
 *
 * 所以这里两样都做：会话随播放页创建、离开即释放；通知在「有片源且已起播」期间维持，
 * 暂停时仍然保留（用户可以在通知栏里直接恢复播放）。
 *
 * ## 为什么不用 `MediaSessionService`
 *
 * `MediaSessionService` 是「播放器住在服务里、界面通过 `MediaController` 遥控」的路子，
 * 适合后台长期播放。本项目**退后台即暂停**（见 [PlayerScreen] 里的 `ON_STOP` 处理），
 * 不需要后台常驻，也就不需要前台服务 —— 把播放器留在 Composable 里、只补一个会话与通知，
 * 改动面最小，也不会把「弹幕时钟 / 字幕轨道 / 手势」这些直接读 `player` 的代码全部重写一遍。
 *
 * ## 线程
 *
 * 构造与所有方法都必须在**主线程**调用：`MediaSession` 要求与播放器在同一个 looper 上，
 * `ExoPlayer` 是播放页在主线程建的；[PlaybackActionReceiver] 的 `onReceive` 也在主线程。
 */
@OptIn(UnstableApi::class)
class PlaybackMediaSession(context: Context, private val player: Player) {

    private val appContext: Context = context.applicationContext
    private val notificationManager = NotificationManagerCompat.from(appContext)

    /** 通知上显示的标题 / 副标题（由播放页按当前文件与集数喂进来）。 */
    private var title: String = ""
    private var subtitle: String = ""

    /**
     * 会话本体。`setSessionActivity` 是给系统控件用的：点一下控件上的标题区域回到 App。
     *
     * 不设 `setId`：播放页同一时刻只有一个，进程内不会撞 id。
     */
    private val session: MediaSession = MediaSession.Builder(appContext, player)
        .setSessionActivity(openAppPendingIntent())
        .build()

    /**
     * 只监听「会让通知内容变化」的事件。**进度不在其中** —— 通知上的进度条由系统控件
     * 直接读会话的播放状态（会话自己会周期性上报位置），每 200ms 重发一次通知纯属浪费。
     */
    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) = refresh()
        override fun onPlaybackStateChanged(playbackState: Int) = refresh()
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = refresh()
        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) = refresh()
    }

    init {
        ensureChannel()
        player.addListener(listener)
        // 通知按钮走的是 manifest 里注册的静态广播接收器，它拿不到 Composable 的实例，
        // 只能靠这个「当前唯一的会话」引用把动作转回来。
        active = this
    }

    /** 播放页换集 / 标题变化时调用；内容没变就不重发通知。 */
    fun updateMetadata(title: String, subtitle: String) {
        if (this.title == title && this.subtitle == subtitle) return
        this.title = title
        this.subtitle = subtitle
        refresh()
    }

    /** 通知上的「播放 / 暂停」。播完后再点播放从头开始（否则会停在片尾不动）。 */
    fun togglePlayPause() {
        if (player.isPlaying || player.playWhenReady) {
            player.pause()
            return
        }
        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
        player.play()
    }

    /** 通知上的「快退 / 快进 15 秒」。 */
    fun seekBy(deltaMs: Long) {
        val duration = player.duration
        val target = (player.currentPosition + deltaMs).coerceAtLeast(0L)
        player.seekTo(if (duration > 0L) target.coerceAtMost(duration) else target)
    }

    /** 离开播放页时调用：撤通知 → 解绑监听 → 释放会话。顺序不能反（会话还引用着播放器）。 */
    fun release() {
        if (active === this) active = null
        player.removeListener(listener)
        notificationManager.cancel(NOTIFICATION_ID)
        session.release()
    }

    // ── 通知 ────────────────────────────────────────────────────

    /** 有片源、且已经过了 `IDLE`（起播中 / 已就绪 / 播完）才值得挂通知。 */
    private fun shouldShow(): Boolean =
        player.currentMediaItem != null && player.playbackState != Player.STATE_IDLE

    /**
     * Android 13+ 没给通知权限时 `notify` 不会抛异常、但也不会显示，
     * 这里主动查一次：没权限就干脆不发（顺带把可能残留的通知撤掉）。
     */
    private fun canPostNotifications(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return notificationManager.areNotificationsEnabled()
    }

    private fun refresh() {
        if (!shouldShow() || !canPostNotifications()) {
            notificationManager.cancel(NOTIFICATION_ID)
            return
        }
        runCatching { notificationManager.notify(NOTIFICATION_ID, buildNotification()) }
    }

    private fun buildNotification(): Notification {
        val playing = player.isPlaying
        val style = MediaStyleNotificationHelper.MediaStyle(session)

        val builder = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_play)
            .setContentTitle(title.ifBlank { appContext.getString(R.string.app_name) })
            .setContentText(subtitle)
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            // 锁屏上也要能看见控制按钮（本地视频不存在「通知内容敏感」的问题）
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            // 媒体通知只该有画面、不该有声音 / 震动 / 弹横幅
            .setSilent(true)
            .setShowWhen(false)
            // 播放中不可划掉（划掉就等于失去控制）；暂停后允许划掉
            .setOngoing(playing)
            .setContentIntent(openAppPendingIntent())
            .addAction(
                Media3R.drawable.media3_icon_skip_back_15,
                appContext.getString(R.string.player_notif_rewind_15),
                ACTION_REWIND,
            )
            .addAction(
                if (playing) Media3R.drawable.media3_icon_pause else Media3R.drawable.media3_icon_play,
                appContext.getString(
                    if (playing) R.string.player_notif_pause else R.string.player_notif_play,
                ),
                ACTION_TOGGLE,
            )
            .addAction(
                Media3R.drawable.media3_icon_skip_forward_15,
                appContext.getString(R.string.player_notif_forward_15),
                ACTION_FORWARD,
            )

        // 折叠态只留「播放 / 暂停」一个按钮（其余两个在展开态）。
        // 必须等 action 都加完再设：它会按下标校验，越界直接抛。
        style.setShowActionsInCompactView(1)

        return builder.build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                appContext.getString(R.string.player_notif_channel_name),
                // LOW：出现在通知栏与控制中心，但**不**响铃、不弹横幅
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = appContext.getString(R.string.player_notif_channel_description)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
    }

    private fun openAppPendingIntent(): PendingIntent {
        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            appContext,
            REQUEST_OPEN_APP,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun actionIntent(action: String): PendingIntent = PendingIntent.getBroadcast(
        appContext,
        // 每个动作一个固定的 requestCode，避免三个 PendingIntent 互相覆盖
        action.hashCode(),
        Intent(appContext, PlaybackActionReceiver::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun NotificationCompat.Builder.addAction(
        iconRes: Int,
        title: String,
        action: String,
    ): NotificationCompat.Builder = addAction(iconRes, title, actionIntent(action))

    companion object {
        /** 通知按钮的动作名。接收器按它分发，见 [PlaybackActionReceiver]。 */
        const val ACTION_TOGGLE = "com.solidplayer.action.MEDIA_TOGGLE"
        const val ACTION_REWIND = "com.solidplayer.action.MEDIA_REWIND"
        const val ACTION_FORWARD = "com.solidplayer.action.MEDIA_FORWARD"

        /** 通知上「快退 / 快进」的步长。 */
        const val SEEK_STEP_MS = 15_000L

        private const val CHANNEL_ID = "solidplayer_playback"
        private const val NOTIFICATION_ID = 0x5011
        private const val REQUEST_OPEN_APP = 0x5012

        /**
         * 当前唯一存活的会话，供 [PlaybackActionReceiver] 把通知按钮转回播放器。
         *
         * 播放页同一时刻只有一个；离开播放页时 [release] 会清掉，不会长期持有播放器。
         */
        @Volatile
        private var active: PlaybackMediaSession? = null

        /** 通知按钮的统一入口（[PlaybackActionReceiver] 用）。 */
        internal fun handleAction(action: String?) {
            val session = active ?: return
            when (action) {
                ACTION_TOGGLE -> session.togglePlayPause()
                ACTION_REWIND -> session.seekBy(-SEEK_STEP_MS)
                ACTION_FORWARD -> session.seekBy(SEEK_STEP_MS)
            }
        }
    }
}
