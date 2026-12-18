package moe.forpleuvoir.ibukigourd.ui.sokitsu.theme

import androidx.compose.foundation.LocalContextMenuRepresentation
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import moe.forpleuvoir.compose_minecraft.platform.textinput.LocalImePreeditRepresentation
import moe.forpleuvoir.compose_minecraft.platform.ui.LocalShadowLight
import moe.forpleuvoir.ibukigourd.ui.sokitsu.ProvideTextStyle
import moe.forpleuvoir.ibukigourd.ui.sokitsu.rememberSokitsuImePreeditRepresentation
import moe.forpleuvoir.ibukigourd.ui.sokitsu.menu.SokitsuContextMenuRepresentation
import moe.forpleuvoir.ibukigourd.util.contrasting

/**
 * Sokitsu 像素放大器（Int）：渲染时 **1 个逻辑像素放大为 N×N 的屏幕像素块**。
 *
 * 与素材密度（[moe.forpleuvoir.ibukigourd.ui.sokitsu.texture.atlas.SokitsuLayerSprite.density]，
 * Int，@1x/@2x）正交：源图 1 像素最终占屏 = `pixelScale / sprite.density` 个屏幕像素。
 *
 * **必须为整数**（类型即约束）：非整数倍会导致纹素块大小不均、像素风边缘模糊。
 * 当前缺省 3。
 */
val LocalSokitsuPixelScale: ProvidableCompositionLocal<Int> = staticCompositionLocalOf { 3 }

/**
 * 当前作用域内 [moe.forpleuvoir.ibukigourd.ui.sokitsu.draw.sokitsuSprite] 的默认染色色。
 *
 * 默认为 [Color.Unspecified]，语义是"本作用域不干预，继续按组件 token 映射表 +
 * [LocalColorScheme] 解析"。可通过 [CompositionLocalProvider] 在子树内整体切换为
 * secondary / error / 自定义色；组件 `Colors` 工厂处显式传参则优先级最高。
 *
 * 它在组件 token 回退链中位于中间一级：
 * `调用点传参` > `本作用域` > `组件 token 表` > `主题槽位`。
 */
val LocalSokitsuColor: ProvidableCompositionLocal<Color> =
    staticCompositionLocalOf { Color.Unspecified }

object SokitsuTheme {

    val colorScheme: ColorScheme
        @Composable @ReadOnlyComposable
        get() = LocalColorScheme.current

    /**
     * 当前像素放大倍率（1 逻辑像素 → N×N 屏幕像素块）：
     * 来自全局 [SokitsuThemeMeta.pixelScale]（资源包可覆盖，缺省 3），见 [LocalSokitsuPixelScale]。
     */
    val pixelScale: Int
        @Composable @ReadOnlyComposable
        get() = SokitsuThemeMeta.pixelScale

    /**
     * 当前生效的选中/焦点外框指示色：
     * 取 [LocalSelectedOutlineColor] 提供的值；未指定（[Color.Unspecified]）时自动计算与**主色**
     * 对比度最大的醒目颜色（互补色相 + 明度对立，见 [moe.forpleuvoir.ibukigourd.util.contrasting]）。
     */
    val selectedOutlineColor: Color
        @Composable @ReadOnlyComposable
        get() = LocalSelectedOutlineColor.current.takeOrElse { colorScheme.primary.contrasting() }

    val typography: Typography
        @Composable @ReadOnlyComposable
        get() = LocalTypography.current

}

/**
 * 当前生效的配色：配置里的主题配色（[SokitsuThemeOverride.scheme]）优先，
 * 否则取资源包 meta 中当前亮/暗 section（[SokitsuThemeMeta.colorScheme]），
 * 亮暗由**操作系统**偏好探测（[systemTheme]，[ThemeType.Unknown] 按浅色）。
 *
 * [SokitsuTheme] 的缺省色就是它；不经 [SokitsuTheme] 而需要"按当前主题取一份配色"的场合
 * （如提示宿主的自建场景）也用它。
 */
@Composable
@ReadOnlyComposable
fun currentSokitsuColorScheme(): ColorScheme =
    SokitsuThemeOverride.scheme ?: SokitsuThemeMeta.colorScheme(systemTheme())

/**
 * Sokitsu 主题入口。
 *
 * 颜色来源（优先级高 → 低）：
 * 1. 显式传入的 [colorScheme]（完全接管，逃生舱）；
 * 2. 配置里的主题配色（[SokitsuThemeOverride.scheme]，用户在配置界面选的方案）；
 * 3. 全局 [SokitsuThemeMeta] 中当前亮/暗 section（资源包定义，缺槽回落内置工厂默认），
 *    亮暗由**操作系统**偏好探测（[systemTheme]，[ThemeType.Unknown] 按浅色）。
 *
 * 2 / 3 即 [currentSokitsuColorScheme]。
 *
 * [pixelScale] 与组件默认尺寸/内边距同样来自全局 [SokitsuThemeMeta]，
 * 资源重载时整体刷新，无需重新进入界面。
 *
 * @param colorScheme 显式指定的配色方案；未指定时按 [currentSokitsuColorScheme] 解析
 */
@Composable
fun SokitsuTheme(
    colorScheme: ColorScheme = currentSokitsuColorScheme(),
    typography: Typography = SokitsuTheme.typography,
    pixelScale: Int = SokitsuThemeMeta.pixelScale,
    content: @Composable () -> Unit,
) {
    val rememberedColors = remember { colorScheme.copy() }.apply { updateColorsFrom(colorScheme) }
    val selectionColors = rememberTextSelectionColors(rememberedColors)
    CompositionLocalProvider(
        LocalColorScheme provides rememberedColors,
        LocalContentColor provides rememberedColors.onBackground,
        LocalIndication provides SokitsuIndicationNodeFactory,
        LocalTextSelectionColors provides selectionColors,
        LocalTypography provides typography,
        LocalSokitsuPixelScale provides pixelScale,
        LocalShadowLight provides SokitsuThemeMeta.shadowLight,
        LocalContextMenuRepresentation provides SokitsuContextMenuRepresentation,
    ) {
        ProvideTextStyle(value = typography.body) {
            CompositionLocalProvider(
                LocalImePreeditRepresentation provides rememberSokitsuImePreeditRepresentation(),
            ) {
                content()
            }
        }
    }
}
