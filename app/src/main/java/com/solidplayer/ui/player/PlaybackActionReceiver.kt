package com.solidplayer.ui.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 媒体通知上三个按钮（快退 15s / 播放暂停 / 快进 15s）的落点。
 *
 * 通知的 `PendingIntent` 指向这里（显式 Intent，且 `exported=false`），
 * 真正的动作交给 [PlaybackMediaSession.handleAction] —— 接收器本身拿不到播放页里的
 * 播放器实例，只负责把动作名转过去。
 *
 * `onReceive` 跑在主线程，与 `ExoPlayer` 所在的 looper 一致，可以直接操作播放器。
 */
class PlaybackActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        PlaybackMediaSession.handleAction(intent.action)
    }
}
