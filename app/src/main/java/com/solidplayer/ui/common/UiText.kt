package com.solidplayer.ui.common

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.res.stringResource

/**
 * 状态里存的「要显示给用户的文字」。
 *
 * ### 为什么需要它
 * ViewModel 不该持有 `Context`，也就没法自己 `getString`。可提示、状态文案又必须能翻译，
 * 于是把「显示什么」和「怎么显示」分开：
 * - ViewModel 只产出 [UiText]（资源 id + 参数，或已经成形的原始文本）；
 * - 界面层在 Composable 里调 [asString] 换成真正的 `String`。
 *
 * ### [Raw] 用在哪
 * 来自网络 / 异常的详情（`failure.message`、文件名、作品名）—— 它们本来就不是可翻译的文案，
 * 但仍然要拼进一句可翻译的提示里，这时用 [Res] 带参数即可；整条都是外部文本时才用 [Raw]。
 */
@Immutable
sealed interface UiText {

    /** 已经是成形的文本，不做翻译。 */
    @Immutable
    data class Raw(val value: String) : UiText

    /** 字符串资源 id + 可选的格式化参数（对应 `stringResource(id, *args)`）。 */
    @Immutable
    data class Res(@StringRes val id: Int, val args: List<Any> = emptyList()) : UiText

    /**
     * 换成真正的文本。**只能在 Composable 里调用** —— `LaunchedEffect` / 协程块里不行，
     * 那种地方要先在 Composable 体里取好 `String` 再用。
     */
    @Composable
    fun asString(): String = when (this) {
        is Raw -> value
        is Res -> if (args.isEmpty()) stringResource(id) else stringResource(id, *args.toTypedArray())
    }

    companion object {
        /** 资源 id + 参数的简写。 */
        fun res(@StringRes id: Int, vararg args: Any): Res = Res(id, args.toList())
    }
}
