package moe.forpleuvoir.ibukigourd.ui.sokitsu

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import moe.forpleuvoir.compose_minecraft.platform.textinput.ImePreeditRepresentation
import moe.forpleuvoir.compose_minecraft.platform.textinput.ImePreeditText
import moe.forpleuvoir.ibukigourd.ui.sokitsu.draw.sokitsuSprite
import moe.forpleuvoir.ibukigourd.ui.sokitsu.texture.atlas.SokitsuSprite
import moe.forpleuvoir.ibukigourd.ui.sokitsu.theme.resolve
import moe.forpleuvoir.ibukigourd.ui.sokitsu.tooltip.TooltipDefaults
import moe.forpleuvoir.ibukigourd.ui.sokitsu.tooltip.TooltipTokens

/**
 * Sokitsu 风格的输入法预编辑框：气泡体容器（无箭头）+ 只读组合文本与光标。
 *
 * 容器复用 [TooltipDefaults] 的气泡体精灵与内边距，配色取 [TooltipTokens]；
 * 文本样式取当前 [LocalTextStyle]，光标色取 [TextFieldTokens.Cursor]。
 * 框体尺寸由文本内容撑开。
 *
 * @param text 组合中的预编辑文本
 * @param caretPosition 光标在 [text] 中的 UTF-16 偏移
 * @param modifier 修饰，作用于容器（背景精灵绘制在内边距之外）
 * @param color 气泡体染色色，未指定按 [TooltipTokens.Body] 解析
 * @param contentColor 文本色，未指定按 [TooltipTokens.Content] 解析
 * @param cursorColor 光标色，未指定按 [TextFieldTokens.Cursor] 解析
 * @param contentPadding 内容内边距，默认 [TooltipDefaults.padding]
 * @param backgroundSprite 气泡体纹理，默认 [TooltipDefaults.bodySprite]
 */
@Composable
fun SokitsuImePreedit(
    text: String,
    caretPosition: Int,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    contentColor: Color = Color.Unspecified,
    cursorColor: Color = Color.Unspecified,
    contentPadding: PaddingValues = TooltipDefaults.padding,
    backgroundSprite: SokitsuSprite = TooltipDefaults.bodySprite(),
) {
    val resolvedColor = color.resolve(TooltipTokens.Body)
    val resolvedContent = contentColor.resolve(TooltipTokens.Content)
    val resolvedCursor = cursorColor.resolve(TextFieldTokens.Cursor)
    Box(
        modifier = modifier
            .sokitsuSprite(backgroundSprite, resolvedColor)
            .padding(contentPadding),
    ) {
        ImePreeditText(
            text = text,
            caretPosition = caretPosition,
            style = LocalTextStyle.current.copy(color = resolvedContent),
            cursorColor = resolvedCursor,
        )
    }
}

/**
 * 创建经 [SokitsuImePreedit] 呈现的 `ImePreeditRepresentation`。
 *
 * 预编辑框由平台的预编辑宿主在独立弹层中组合，不继承内容子树的 CompositionLocal。
 * 本函数捕获调用处的 `CompositionLocalContext`，在预编辑内容外层重新提供，
 * 使框内读到与调用处一致的主题配色、字体、密度与像素放大倍率。
 */
@Composable
fun rememberSokitsuImePreeditRepresentation(): ImePreeditRepresentation {
    val localContext = rememberUpdatedState(currentCompositionLocalContext)
    return remember {
        ImePreeditRepresentation { text, caretPosition ->
            CompositionLocalProvider(localContext.value) {
                SokitsuImePreedit(text, caretPosition)
            }
        }
    }
}
