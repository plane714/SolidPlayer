package com.solidplayer.ui.theme

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Material 3 Expressive 动效体系（弹簧物理令牌）。
 *
 * ### 为什么放在主题层自声明，而不是直接调 `MotionScheme.expressive()`
 * 本项目锁定稳定版 Compose BOM `2026.09.00`（`material3-android:1.4.0`）。经核实，
 * 官方 `MotionScheme` 接口与 `MotionScheme.expressive()` 在 `1.4.0` 稳定版中仍为 `internal`，
 * 仅在 alpha 分支公开。按设计规范（`docs/DESIGN_SPEC.md` §六/§七）：**不虚构 API、不引入不稳定依赖**。
 *
 * 这里严格采用 `material3 1.4.0` 内置 `ExpressiveMotionTokens` 的官方弹簧参数，
 * 并保持与官方 `MotionScheme` 一致的 6 档语义接口（空间类 `Spatial` + 效果类 `Effects`，各分 fast / default / slow），
 * 待未来稳定版 Material 3 正式公开 `MotionScheme.expressive()` 时可平滑替换为官方实现。
 *
 * ### 选用指南
 * - **Spatial（空间位移 / 尺寸 / 展开收起）**：带轻微过冲弹性（阻尼 0.6–0.8），用于页面转场、面板滑入、列表展开与重排。
 *   - `fastSpatial`：微交互、开关、小控件形变与按压回弹
 *   - `defaultSpatial`：局部展开、卡片/弹窗内容切换、设置二级页转场
 *   - `slowSpatial`：大面积/全屏级容器运动
 * - **Effects（透明度 / 颜色渐变）**：临界阻尼（阻尼 1.0，**无过冲**），避免透明度或色值越界闪烁。
 *   - `fastEffects`：图标高亮、徽标/状态色切换
 *   - `defaultEffects`：标题交叉淡入淡出、浮层显隐
 *   - `slowEffects`：大面积背景与遮罩渐变
 */
@Immutable
data class SolidPlayerMotion(
    val defaultSpatialDamping: Float = DEFAULT_SPATIAL_DAMPING,
    val defaultSpatialStiffness: Float = DEFAULT_SPATIAL_STIFFNESS,
    val fastSpatialDamping: Float = FAST_SPATIAL_DAMPING,
    val fastSpatialStiffness: Float = FAST_SPATIAL_STIFFNESS,
    val slowSpatialDamping: Float = SLOW_SPATIAL_DAMPING,
    val slowSpatialStiffness: Float = SLOW_SPATIAL_STIFFNESS,
    val defaultEffectsDamping: Float = DEFAULT_EFFECTS_DAMPING,
    val defaultEffectsStiffness: Float = DEFAULT_EFFECTS_STIFFNESS,
    val fastEffectsDamping: Float = FAST_EFFECTS_DAMPING,
    val fastEffectsStiffness: Float = FAST_EFFECTS_STIFFNESS,
    val slowEffectsDamping: Float = SLOW_EFFECTS_DAMPING,
    val slowEffectsStiffness: Float = SLOW_EFFECTS_STIFFNESS,
) {
    /** 标准空间运动弹簧（阻尼 0.8 / 刚度 380）。 */
    fun <T> defaultSpatialSpec(visibilityThreshold: T? = null): FiniteAnimationSpec<T> =
        springSpec(defaultSpatialDamping, defaultSpatialStiffness, visibilityThreshold)

    /**
     * 无过冲标准空间弹簧（临界阻尼 1.0 / 刚度 380）。
     *
     * 专用于全屏贴边推拉转场（如包含 `SurfaceView` 的播放页进出），
     * 避免弹性过冲在屏幕边缘露出底色缝。
     */
    fun <T> noOvershootSpatialSpec(visibilityThreshold: T? = null): FiniteAnimationSpec<T> =
        springSpec(NO_OVERSHOOT_SPATIAL_DAMPING, defaultSpatialStiffness, visibilityThreshold)

    /** 快速空间运动弹簧（阻尼 0.6 / 刚度 800）。 */
    fun <T> fastSpatialSpec(visibilityThreshold: T? = null): FiniteAnimationSpec<T> =
        springSpec(fastSpatialDamping, fastSpatialStiffness, visibilityThreshold)

    /** 舒缓空间运动弹簧（阻尼 0.8 / 刚度 200）。 */
    fun <T> slowSpatialSpec(visibilityThreshold: T? = null): FiniteAnimationSpec<T> =
        springSpec(slowSpatialDamping, slowSpatialStiffness, visibilityThreshold)

    /** 标准效果（透明度 / 颜色）弹簧（阻尼 1.0 / 刚度 1600，无过冲）。 */
    fun <T> defaultEffectsSpec(visibilityThreshold: T? = null): FiniteAnimationSpec<T> =
        springSpec(defaultEffectsDamping, defaultEffectsStiffness, visibilityThreshold)

    /** 快速效果弹簧（阻尼 1.0 / 刚度 3800，无过冲）。 */
    fun <T> fastEffectsSpec(visibilityThreshold: T? = null): FiniteAnimationSpec<T> =
        springSpec(fastEffectsDamping, fastEffectsStiffness, visibilityThreshold)

    /** 舒缓效果弹簧（阻尼 1.0 / 刚度 800，无过冲）。 */
    fun <T> slowEffectsSpec(visibilityThreshold: T? = null): FiniteAnimationSpec<T> =
        springSpec(slowEffectsDamping, slowEffectsStiffness, visibilityThreshold)

    private fun <T> springSpec(
        dampingRatio: Float,
        stiffness: Float,
        visibilityThreshold: T?,
    ): SpringSpec<T> = spring(
        dampingRatio = dampingRatio,
        stiffness = stiffness,
        visibilityThreshold = visibilityThreshold,
    )

    companion object {
        // 与 androidx.compose.material3.tokens.ExpressiveMotionTokens (material3 1.4.0) 逐项一致
        const val DEFAULT_SPATIAL_DAMPING = 0.8f
        const val NO_OVERSHOOT_SPATIAL_DAMPING = 1.0f
        const val DEFAULT_SPATIAL_STIFFNESS = 380f
        const val FAST_SPATIAL_DAMPING = 0.6f
        const val FAST_SPATIAL_STIFFNESS = 800f
        const val SLOW_SPATIAL_DAMPING = 0.8f
        const val SLOW_SPATIAL_STIFFNESS = 200f

        const val DEFAULT_EFFECTS_DAMPING = 1.0f
        const val DEFAULT_EFFECTS_STIFFNESS = 1600f
        const val FAST_EFFECTS_DAMPING = 1.0f
        const val FAST_EFFECTS_STIFFNESS = 3800f
        const val SLOW_EFFECTS_DAMPING = 1.0f
        const val SLOW_EFFECTS_STIFFNESS = 800f
    }
}

/** 默认的 M3 Expressive 动效令牌实例。 */
internal val ExpressiveMotion = SolidPlayerMotion()

/** 供 [ExpressiveTheme.motion] 读取的 CompositionLocal。 */
internal val LocalSolidPlayerMotion = staticCompositionLocalOf { ExpressiveMotion }
