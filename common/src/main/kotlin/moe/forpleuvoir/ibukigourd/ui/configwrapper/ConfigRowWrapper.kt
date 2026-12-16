package moe.forpleuvoir.ibukigourd.ui.configwrapper

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.launch
import moe.forpleuvoir.compose_minecraft.platform.ui.thenIf
import moe.forpleuvoir.compose_minecraft.platform.ui.thenIfNotNull
import moe.forpleuvoir.ibukigourd.config.translateComment
import moe.forpleuvoir.ibukigourd.config.translateText
import moe.forpleuvoir.ibukigourd.config.translateText
import moe.forpleuvoir.ibukigourd.lang.IGLang
import moe.forpleuvoir.ibukigourd.text.InlineStyleText
import moe.forpleuvoir.ibukigourd.text.Literal
import moe.forpleuvoir.ibukigourd.text.plainText
import moe.forpleuvoir.ibukigourd.ui.sokitsu.Icon
import moe.forpleuvoir.ibukigourd.ui.sokitsu.IconButton
import moe.forpleuvoir.ibukigourd.ui.sokitsu.IconButtonDefaults
import moe.forpleuvoir.ibukigourd.ui.sokitsu.Icons
import moe.forpleuvoir.ibukigourd.ui.sokitsu.Text
import moe.forpleuvoir.ibukigourd.ui.sokitsu.TextFieldDefaults
import moe.forpleuvoir.ibukigourd.ui.sokitsu.hoverHighlight
import moe.forpleuvoir.ibukigourd.ui.sokitsu.theme.SokitsuTheme
import moe.forpleuvoir.ibukigourd.text.InlineStyleText
import moe.forpleuvoir.ibukigourd.ui.sokitsu.theme.resolve
import moe.forpleuvoir.ibukigourd.ui.sokitsu.tooltip.tooltip
import kotlinx.coroutines.flow.MutableStateFlow
import moe.forpleuvoir.ibukigourd.config.ClientModConfigManager
import moe.forpleuvoir.ibukigourd.config.profile.ConfigProfileScope
import moe.forpleuvoir.ibukigourd.config.profile.ProfileSelection
import moe.forpleuvoir.ibukigourd.mod.config.IGConfig
import moe.forpleuvoir.ibukigourd.ui.util.rememberKeyPressedState
import moe.forpleuvoir.nebula.common.api.Resettable
import moe.forpleuvoir.nebula.config.Config
import moe.forpleuvoir.nebula.config.ConfigNode
import moe.forpleuvoir.nebula.config.ValueOrigin
import moe.forpleuvoir.nebula.config.origin

/**
 * 配置行的布局参数与层级——用 CompositionLocal 提供，允许在子树内整体覆盖。
 *
 * 与 sokitsu 组件的 `*Theme` meta 不同：这些是**页面排版量**而非主题量，所以不做 meta 段，
 * 只在组件内用 CompositionLocal 暴露（外层想整体调行距 / 缩进时不必逐个传参）。
 */
object ConfigRowWrapper {

    /** 行内边距。 */
    val LocalPadding = staticCompositionLocalOf { ConfigRowDefaults.Padding }

    /** 名字列与右侧控件列的间距。 */
    val LocalSpacing = staticCompositionLocalOf { ConfigRowDefaults.Spacing }

    /** 当前行层级：0 为顶层，>0 为分组嵌套（决定缩进与是否画分割线）。 */
    val LocalLevel = compositionLocalOf { 0 }

    /** 行首图标槽位（分组 / 类型图标）。 */
    val LocalIcon = compositionLocalOf<(@Composable () -> Unit)?> { null }

    /**
     * 面包屑：显示在配置名之前的"所属分组"前缀。
     *
     * 默认 null（不显示）；搜索结果这类**跨分组的平铺列表**里由调用方提供，
     * 用来消歧同名项（`test_int` 这类名字在多个分组下都会出现）。
     */
    val LocalBreadcrumb = compositionLocalOf<String?> { null }

    /** 当前生效的内边距。 */
    val padding: ConfigRowPadding
        @Composable @ReadOnlyComposable get() = LocalPadding.current

    /** 当前生效的列间距。 */
    val spacing: Dp
        @Composable @ReadOnlyComposable get() = LocalSpacing.current
}

/**
 * 在当前行内边距之上再增加一段左（start）缩进，用于嵌套层级。
 */
@Composable
fun indentedConfigRowPadding(indent: Dp): ConfigRowPadding = ConfigRowWrapper.padding.indented(indent)

/**
 * 配置行骨架：名称列（标题 + 注释 + 截断时的全文气泡）+ 控件槽 + 重置按钮。
 *
 * 像素风下**不画圆角卡片**：常态行完全透明，悬停时由
 * [moe.forpleuvoir.ibukigourd.ui.sokitsu.hoverHighlight] 铺一层高亮；
 * 分组的边界由 [ConfigGroupWrapper] 的缩进与分割线承担，行自己不做容器。
 *
 * @param config 该行对应的配置节点（取 [ConfigNode.translateText] / [ConfigNode.translateComment]）
 * @param modifier 作用于整行
 * @param horizontalArrangement 名称列与控件列之间的排布
 * @param verticalAlignment 行内垂直对齐
 * @param icon 行首图标槽位，缺省取 [ConfigRowWrapper.LocalIcon]
 * @param resettable 是否显示重置按钮
 * @param onClick 整行点击回调（分组行用来折叠 / 展开）；为 null 时整行不可点
 * @param onReset 重置后的回调
 * @param hoverHighlight 是否由本行自己画悬停底；分组行传 false，由 [ConfigGroupWrapper]
 *   把同一层底铺到"整组"范围上（标题 + 子项），否则只有标题那一行会亮
 * @param interactionSource 交互源；分组行把自己的源传进来，好让悬停底画在整组上
 * @param content 右侧控件槽
 */
@Composable
fun ConfigRowWrapper(
    config: ConfigNode,
    modifier: Modifier = Modifier,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.SpaceBetween,
    verticalAlignment: Alignment.Vertical = Alignment.CenterVertically,
    icon: (@Composable () -> Unit)? = ConfigRowWrapper.LocalIcon.current,
    resettable: Boolean = true,
    onClick: (() -> Unit)? = null,
    onReset: () -> Unit = {},
    hoverHighlight: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }

    Box(
        modifier
            .fillMaxWidth()
            // 分组把这层高亮挪到"整组"上去画（见 ConfigGroupWrapper），本行就不再自己挂
            .thenIf(hoverHighlight) { Modifier.hoverHighlight(source) },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .hoverable(source)
                .thenIfNotNull(onClick) { Modifier.clickable(onClick = it) }
                .padding(ConfigRowWrapper.padding.toPadding()),
            horizontalArrangement = horizontalArrangement,
            verticalAlignment = verticalAlignment,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                icon?.let {
                    it()
                    Spacer(Modifier.width(ConfigRowWrapper.spacing))
                }
                ConfigName(config)
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(ConfigRowWrapper.spacing),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                content()
                if (resettable) ResetButton(config, onReset = { onReset() })
            }
        }
    }
}

/**
 * 配置行的控件区：**固定总宽**，主控件撑满，可选的尾部动作按钮占最后一格。
 *
 * 存在的理由是对齐：行骨架是「名称列（weight 1f）+ 控件区 + 重置按钮」，若各行控件自带宽度、
 * 带尾部按钮的行还会再多出一格，重置按钮列就会一行一个位置、整页看起来是斜的。
 * 这里把总宽固定为 [ConfigControlDefaults.ControlWidth] + 间距 + 一个图标按钮宽：
 * - 单控件行：主控件 `weight(1f)` 撑满，右缘与带按钮的行一致；
 * - 带动作按钮行：主控件恰好占 [ConfigControlDefaults.ControlWidth]，按钮在最后一格。
 *
 * @param modifier 作用于控件区
 * @param action 尾部动作按钮（滑条 ⇄ 数值框切换、编辑、齿轮…），null 时不占位
 * @param content 主控件；需要撑满时给 `Modifier.weight(1f)`
 */
@Composable
fun ConfigControlBlock(
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val blockWidth = ConfigControlDefaults.ControlWidth + ConfigRowWrapper.spacing + IconButtonDefaults.minSize.width
    Row(
        modifier = modifier.width(blockWidth),
        horizontalArrangement = Arrangement.spacedBy(ConfigRowWrapper.spacing),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        content()
        action?.invoke()
    }
}

/**
 * 单行控件的统一高度：直接取文本输入框的默认最小高度（`text_field.min_size`，缺省 56dp）。
 *
 * 滑条组件的高度由 `slider.track_height` 决定（缺省 48dp），比输入框矮一截 ——
 * 同一列里两种控件交替出现时行高就会一跳一跳，因此滑条显式按本高度对齐。
 */
@Composable
fun configControlHeight(): Dp = TextFieldDefaults.meta.minSize.height

/**
 * 编辑浮层的标题：显式给 `title` 字号。
 *
 * `FlexibleDialog` / `AlertDialog` 的 title 槽位都只经 `ProvideContentColorTextStyle` 下发内容色
 * 与 `subtitle` 样式，而 sokitsu 的 `Text` 缺省字号取自**字体自身**的 defaultSizeSp
 * （不是 `LocalTextStyle`），标题因此会退化成正文大小 —— 这里显式给 `subtitle` 字号，
 * 与 AlertDialog 的标题保持同一档。
 */
@Composable
fun ConfigDialogTitle(config: ConfigNode) {
    Text(
        component = InlineStyleText(config.translateText.plainText),
        fontSize = SokitsuTheme.typography.subtitle.fontSize,
    )
}

/**
 * 配置名：标题一行 + 注释一行（超出省略）。
 *
 * 注释被截断时，悬停延迟 [ConfigRowDefaults.TooltipDelay] 后弹出全文气泡；未截断不弹，
 * 避免每行都冒出气泡。
 *
 * @param config 配置节点
 * @param modifier 作用于名称列
 */
@Composable
fun ConfigName(config: ConfigNode, modifier: Modifier = Modifier) {
    var truncated by remember(config) { mutableStateOf(false) }
    val interactionSource = remember(config) { MutableInteractionSource() }

    val nameModifier = modifier.thenIf(truncated) {
        Modifier.tooltip(
            interactionSource = interactionSource,
            delay = ConfigRowDefaults.TooltipDelay,
        ) {
            Text(InlineStyleText(config.translateComment.plainText))
        }
    }

    val breadcrumb = ConfigRowWrapper.LocalBreadcrumb.current
    val title = InlineStyleText(config.translateText.plainText)
        .let { text -> breadcrumb?.takeIf { it.isNotEmpty() }?.let { Literal("$it › ").append(text) } ?: text }

    Column(
        modifier = nameModifier.hoverable(interactionSource),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            component = title,
            color = Color.Unspecified.resolve(ConfigRowTokens.Title),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            component = InlineStyleText(config.translateComment.plainText),
            color = Color.Unspecified.resolve(ConfigRowTokens.Comment),
            maxLines = ConfigRowDefaults.CommentMaxLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { truncated = it.hasVisualOverflow || it.lineCount > 1 },
        )
    }
}

/**
 * 重置按钮：把节点恢复默认值，点击时图标转一圈；已处于默认值（不可重置）时禁用。
 *
 * @param resettable 目标节点
 * @param onReset 重置后的回调
 */
/** 未启用档案时给选择状态收集用的占位流。 */
private val NoProfileSelection = MutableStateFlow<ProfileSelection>(ProfileSelection.Global)

private fun isProfileOverridden(config: Config<*>?, selection: ProfileSelection?): Boolean =
    config != null && selection is ProfileSelection.Custom &&
            config.origin == ValueOrigin.From(ConfigProfileScope.PROFILE_KEY)

/** 重置按钮的点击分派：按住恢复全局键且该项被当前档案覆盖 → 从档案摘除回落全局；否则恢复默认值。 */
private fun applyReset(
    resettable: Resettable,
    resetToGlobal: Boolean,
    config: Config<*>?,
    profileScope: ConfigProfileScope?,
) {
    if (resetToGlobal && config != null && profileScope != null) {
        profileScope.inheritFromActiveProfile(config)
    } else {
        resettable.resetDefault()
    }
}

@Composable
fun ResetButton(resettable: Resettable, onReset: () -> Unit = {}) {
    val isDefault by resettable.asDefaultState()
    val rotation = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    val config = resettable as? Config<*>
    val profileScope = (config?.root as? ClientModConfigManager)?.profileScope
    val selection by (profileScope?.selection ?: NoProfileSelection).collectAsState()
    val holdKey = rememberKeyPressedState(IGConfig.Gui.resetToGlobalKeyCode)
    // 未启用档案（profileScope == null）时不响应修饰键，保持原来的 !isDefault 行为
    val holdToGlobal = profileScope != null && holdKey
    val overridden = isProfileOverridden(config, selection)
    val resetToGlobal = holdToGlobal && overridden
    val enabled = if (holdToGlobal) overridden else !isDefault

    val interactionSource = remember { MutableInteractionSource() }

    IconButton(
        contentPadding = ConfigControlDefaults.IconButtonPadding,
        onClick = {
            applyReset(resettable, resetToGlobal, config, profileScope)
            onReset()
            scope.launch {
                rotation.animateTo(
                    targetValue = rotation.value + 360f,
                    animationSpec = tween(ConfigRowDefaults.ResetAnimation.inWholeMilliseconds.toInt()),
                )
            }
        },
        modifier = Modifier
            .hoverable(interactionSource)
            .tooltip(interactionSource = interactionSource) {
                Text(if (holdToGlobal) IGLang.Misc.resetToGlobal else IGLang.Misc.reset)
            },
        enabled = enabled,
    ) {
        Icon(
            icon = Icons.Reset,
            scale = configIconScale(),
            modifier = Modifier.rotate(rotation.value),
        )
    }
}
