package moe.forpleuvoir.ibukigourd.ui.sokitsu

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.ReorderableLazyListState
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * 表格 DSL 标记：禁止在作用域外混用其它接收者（同 `RadioButtonGroupDsl` 的做法）。
 */
@DslMarker
annotation class TableDsl

/**
 * 列宽。
 *
 * 只有固定宽度与权重两种 —— 二者都不需要跨行测量，因此在 [TableLayout] 与 [LazyTableLayout]
 * 两种内核下表现完全一致。"按内容撑开"的列宽要求知道该列**所有**单元格的最大宽度，
 * 惰性列表结构上拿不到（行没被组合），故不提供。
 */
sealed interface TableColumnWidth {

    /**
     * 固定宽度。**硬约束**：内容比列宽宽时会被压扁（而不是把列撑开），
     * 因此图标按钮这类尺寸固定的内容，列宽要按它的自然尺寸给
     * （例如 `max(IconButtonDefaults.minSize.width, 图标尺寸 + 左右内边距)`）。
     */
    @JvmInline
    value class Fixed(val width: Dp) : TableColumnWidth

    /**
     * 按权重分配行内剩余宽度（同 `RowScope.weight` 语义），并用 [min] / [max] 夹住结果。
     *
     * 夹出来的余额会补给仍然可变的弹性列，因此一行始终正好铺满可用宽度。
     */
    data class Fraction(
        val weight: Float,
        val min: Dp = Dp.Unspecified,
        val max: Dp = Dp.Unspecified,
    ) : TableColumnWidth
}

/**
 * 单元格作用域。
 *
 * 继承 [BoxScope]：单元格内容可用 `Modifier.align(...)` 覆盖列级默认对齐
 * （见 [TableLayoutScope.column] 的 `alignment`）。
 *
 * [dragHandle] 只在 [LazyTableLayout] 开启了行拖拽（`onRowMove` 非 null）且当前行可拖时生效，
 * 其余场合是 no-op。
 */
interface TableCellScope : BoxScope {

    /** 当前行是否正在被拖拽；未开启行拖拽时恒为 `false`。 */
    val isRowDragging: Boolean

    /**
     * 把该修饰符所在的节点变成行拖拽手柄（惯例用法：放在首个列的单元格里，配 `DragHandle`）。
     *
     * 只对当前行的拖拽生效；未开启行拖拽、或当前行不可拖（[TableLayoutScope.spanItem]）时原样返回。
     *
     * @param enabled 手柄是否响应拖拽
     */
    fun Modifier.dragHandle(enabled: Boolean = true): Modifier
}

/**
 * 表格定义作用域：**列（表头 + 宽度 + 单元格）与行数据都写在这里**，组件参数里不出现数据。
 *
 * 行的顺序 = 登记顺序：[TableLayoutScope.spanItem] 与 [TableLayoutScope.rows] 按调用先后排列；
 * [TableLayoutScope.rows] 用的是**它之前**已声明的列，因此 `column(...)` 必须写在 `rows(...)` 前面。
 */
@TableDsl
interface TableLayoutScope<T> {

    /** 固定列宽。 */
    fun fixed(width: Dp): TableColumnWidth = TableColumnWidth.Fixed(width)

    /**
     * 按权重分配剩余宽度的列宽。
     *
     * @param weight 权重（同 `RowScope.weight`）
     * @param min 宽度下限，[Dp.Unspecified] 表示不限制
     * @param max 宽度上限，[Dp.Unspecified] 表示不限制
     */
    fun weight(
        weight: Float = 1f,
        min: Dp = Dp.Unspecified,
        max: Dp = Dp.Unspecified,
    ): TableColumnWidth = TableColumnWidth.Fraction(weight, min, max)

    /**
     * 声明一列：宽度、对齐与表头都和它绑在一起。
     *
     * @param width 列宽
     * @param alignment 单元格内容的默认对齐；单元格内可用 `Modifier.align(...)` 覆盖
     * @param header 表头单元格；**所有列都不声明表头 = 整表没有表头行**
     * @param headerAlignment 表头单元格的对齐，默认居中；与 [alignment] 分开，"表头居中、单元格左对齐"
     *   这类组合不需要额外处理
     * @param cell 单元格内容；`index` 为该元素在本次 `rows(...)` 里的下标
     */
    fun column(
        width: TableColumnWidth,
        alignment: Alignment = Alignment.Center,
        header: (@Composable TableCellScope.() -> Unit)? = null,
        headerAlignment: Alignment = Alignment.Center,
        cell: @Composable TableCellScope.(index: Int, item: T) -> Unit,
    )

    /**
     * 声明一个不属于任何列的整行（分组标题、空状态、分隔行等），占满表宽、不参与列宽分配、
     * 也不参与行拖拽。
     *
     * @param key lazy 列表用的稳定 key；不传时按登记序号生成
     */
    fun spanItem(key: Any? = null, content: @Composable () -> Unit)

    /**
     * 用当前已声明的列渲染 [items] 的每一行。
     *
     * @param items 数据源；本组件只读它，不持有所有权
     * @param key 行 key，须全表唯一；[LazyTableLayout] 开启行拖拽时**必填**（拖拽库按 key 追踪行身份，
     *   未提供时直接报错），同时也是惰性列表的 item key 与滚动位置锚点
     */
    fun rows(items: List<T>, key: ((item: T) -> Any)? = null)
}

/**
 * 表格（eager）：每行都是一个 [Row]，每格按列宽挂 `width` / `weight`，
 * 因此**列对齐是结构性的**，不依赖任何跨行测量。
 *
 * 表头（[TableLayoutScope.column] 的 `header`）：
 * - [fixedHeader] 为 true 且至少一列声明了表头 → 表头排在滚动区**之外**、恒在顶部，
 *   表体由本组件自持 [scrollState]（**要求外层给出有界高度**，例如 `fillMaxSize()` 或 `height(...)`）；
 * - 否则表头作为表体第一行随之滚动，本组件**不自持滚动**（滚动由调用方挂在 [modifier] 上，
 *   例如 `Modifier.verticalScroll(...)`）。
 *
 * 所有行都会被组合：**任何一次数据变化（增删、重排）都要重组并重排整张表**，几百行会明显掉帧，
 * 因此它只适合几十行以内的表格；行数大或需要拖拽排序用 [LazyTableLayout]（它每次数据变化只更新
 * 可见行）。
 *
 * @param modifier 作用于整表
 * @param fixedHeader 是否把表头钉在顶部（见上）
 * @param rowGap 行间距
 * @param columnGap 列间距
 * @param scrollState 固定表头时表体所用的滚动状态，可直接交给 `VerticalFlatScroller`；不固定表头时不使用
 * @param rowModifier 逐行附加的修饰（悬停底色、选中态等），参数为该行在所属 `rows(...)` 里的下标；
 *   是 composable 函数类型，可以直接读悬停 / 动画状态
 * @param headerModifier 表头行的附加修饰；固定表头时表头浮在内容之上，给它一个**不透明底色**
 *   才能盖住从下方滚过的行
 * @param content 列与行的声明
 */
@Composable
fun <T> TableLayout(
    modifier: Modifier = Modifier,
    fixedHeader: Boolean = true,
    rowGap: Dp = TableLayoutDefaults.RowGap,
    columnGap: Dp = TableLayoutDefaults.ColumnGap,
    scrollState: ScrollState = rememberScrollState(),
    rowModifier: @Composable (index: Int) -> Modifier = { Modifier },
    headerModifier: Modifier = Modifier,
    content: TableLayoutScope<T>.() -> Unit,
) {
    val description = TableDescriptionBuilder<T>().apply(content)
        .build(requireItemKey = false, headerInList = !fixedHeader)
    val pinnedHeader = fixedHeader && description.hasHeader

    BoxWithConstraints(modifier = modifier, propagateMinConstraints = true) {
        val widths = resolveColumnWidths(description.columns.map { it.width }, maxWidth, columnGap)

        if (pinnedHeader) {
            Column(modifier = Modifier.fillMaxWidth()) {
                TableHeaderRow(description.columns, widths, columnGap, headerModifier)
                Spacer(Modifier.height(rowGap))
                Box(Modifier.weight(1f).verticalScroll(scrollState)) {
                    Column(verticalArrangement = Arrangement.spacedBy(rowGap)) {
                        TableBodyContent(description, widths, columnGap, rowModifier)
                    }
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(rowGap)) {
                if (description.hasHeader) TableHeaderRow(description.columns, widths, columnGap, headerModifier)
                TableBodyContent(description, widths, columnGap, rowModifier)
            }
        }
    }
}

/**
 * 表格（lazy）：行是 `LazyColumn` 的 item，只有可见行被组合；列对齐与 [TableLayout] 同构
 * （每行一个 [Row]、每格挂 `width` / `weight`），因此惰性化不会让列错位。
 *
 * 表头：[fixedHeader] 为 true 且至少一列声明了表头时，表头排在惰性列表**之外**、恒在列表上方
 * （与 [TableLayout] 同义），行在表头下方的视口里滚动、被视口裁在表头下沿，不会从表头下面穿过去；
 * 否则表头是列表的首个 item，随内容一起滚走。
 *
 * 行拖拽（[onRowMove]）：内部用 `reorderable` 的 `ReorderableItem` 包装每一行，
 * 拖拽手柄由单元格作用域的 `Modifier.dragHandle()` 提供（见 [TableCellScope.dragHandle]）。
 * 表头与 [TableLayoutScope.spanItem] 不参与拖拽（后者会随行让位，但本身不可拖）。
 *
 * @param modifier 作用于整表；[fixedHeader] 生效时它挂在"表头 + 列表"的列上，需要外层给出**有界高度**
 * @param fixedHeader 是否把表头钉在列表上方（不随内容滚动）
 * @param rowGap 行间距
 * @param columnGap 列间距
 * @param listState 列表状态，可直接交给 `VerticalFlatScroller`
 * @param rowModifier 逐行附加的修饰，参数为该行在所属 `rows(...)` 里的下标（同上，可读 composition 状态）
 * @param rowAnimateItemModifier 行（含 [TableLayoutScope.spanItem]）的条目动画修饰，默认
 *   `Modifier.animateItem()`；例如传 `{ Modifier.animateItem(fadeInSpec = null) }` 可关掉新增行的淡入
 *   （保留删除淡出与位移）
 * @param headerModifier 表头行的附加修饰（底色、间距等）；表头与列表不重叠，不需要不透明底色
 * @param listTrailing 列表体右侧的附加内容（如滚动条）：与列表体同高，[fixedHeader] 生效时排在表头下方
 * @param onRowMove 行拖拽落点回调，参数是**可拖拽行的序号**（跳过表头与 `spanItem`，按
 *   `rows(...)` 的登记顺序连续编号）；为 null 时完全不接入拖拽。开启后每个 `rows(...)` 必须给 `key`
 * @param content 列与行的声明
 */
@Composable
fun <T> LazyTableLayout(
    modifier: Modifier = Modifier,
    fixedHeader: Boolean = true,
    rowGap: Dp = TableLayoutDefaults.RowGap,
    columnGap: Dp = TableLayoutDefaults.ColumnGap,
    listState: LazyListState = rememberLazyListState(),
    rowModifier: @Composable (index: Int) -> Modifier = { Modifier },
    rowAnimateItemModifier: LazyItemScope.() -> Modifier = { Modifier.animateItem() },
    headerModifier: Modifier = Modifier,
    listTrailing: (@Composable () -> Unit)? = null,
    onRowMove: ((from: Int, to: Int) -> Unit)? = null,
    content: TableLayoutScope<T>.() -> Unit,
) {
    val description = TableDescriptionBuilder<T>().apply(content)
        .build(requireItemKey = onRowMove != null, headerInList = !fixedHeader)
    val reorderState = if (onRowMove != null) {
        rememberReorderableLazyListState(listState) { from, to ->
            // 惰性 item 序号里含着表头与 spanItem，不能当行号用；按块起点换算（O(块数)，不随行数增长）
            val blocks = description.rowBlocks
            val fromOrdinal = blocks.firstNotNullOfOrNull { it.ordinalAt(from.index) }
            val toOrdinal = blocks.firstNotNullOfOrNull { it.ordinalAt(to.index) }
            if (fromOrdinal != null && toOrdinal != null && fromOrdinal != toOrdinal) {
                onRowMove(fromOrdinal, toOrdinal)
            }
        }
    } else {
        null
    }

    BoxWithConstraints(modifier = modifier, propagateMinConstraints = true) {
        val widths = resolveColumnWidths(description.columns.map { it.width }, maxWidth, columnGap)

        // 行与整行条目：表头钉在列表之外时，这段内容落在表头下方的独立视口里（惰性序号里也没有表头）
        val body: LazyListScope.() -> Unit = {
            description.entries.forEachIndexed { entryIndex, entry ->
                when (entry) {
                    is TableSpanEntry -> {
                        val spanKey = entry.key ?: "$TableSpanKeyPrefix$entryIndex"
                        item(key = spanKey) {
                            if (reorderState != null) {
                                val animateItemModifier = rowAnimateItemModifier()
                                ReorderableTableItem(
                                    state = reorderState,
                                    itemKey = spanKey,
                                    enabled = false,
                                    animateItemModifier = animateItemModifier,
                                ) { entry.content() }
                            } else {
                                entry.content()
                            }
                        }
                    }

                    is TableRowsEntry -> {
                        val columns = entry.columns
                        val itemKey = entry.itemKey
                        val lazyKeys: ((index: Int, item: T) -> Any)? =
                            itemKey?.let { keyOf -> { _, item -> keyOf(item) } }
                        itemsIndexed(items = entry.items, key = lazyKeys) { index, item ->
                            val row: @Composable (Boolean) -> Unit = { dragging ->
                                TableRowContent(
                                    columns = columns,
                                    widths = widths,
                                    index = index,
                                    item = item,
                                    columnGap = columnGap,
                                    modifier = rowModifier(index),
                                    isRowDragging = dragging,
                                )
                            }
                            // 拖拽开启时 itemKey 必非 null（见 TableDescriptionBuilder.build 的校验）
                            if (reorderState != null) {
                                val animateItemModifier = rowAnimateItemModifier()
                                ReorderableTableItem(
                                    state = reorderState,
                                    itemKey = itemKey!!.invoke(item),
                                    enabled = true,
                                    animateItemModifier = animateItemModifier,
                                    content = row,
                                )
                            } else {
                                row(false)
                            }
                        }
                    }
                }
            }
        }

        if (fixedHeader && description.hasHeader) {
            Column(modifier = Modifier.fillMaxWidth()) {
                TableHeaderRow(description.columns, widths, columnGap, headerModifier)
                Spacer(Modifier.height(rowGap))
                // fill = false：列表按内容定高（有上限），短表不会把外层撑到满高
                Row(modifier = Modifier.weight(1f, fill = false).fillMaxWidth()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(rowGap),
                    ) {
                        body()
                    }
                    // 排在表头**下方**、与列表体同高（例如滚动条）
                    listTrailing?.invoke()
                }
            }
        } else {
            Row(modifier = Modifier.fillMaxWidth()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(rowGap),
                ) {
                    if (description.hasHeader) {
                        item(key = TableHeaderKey) { TableHeaderRow(description.columns, widths, columnGap, headerModifier) }
                    }
                    body()
                }
                listTrailing?.invoke()
            }
        }
        }
}

/** 表头作为惰性列表首个 item 时的 key（表头钉在列表之外时用不到；与行 key 同处一个命名空间）。 */
private const val TableHeaderKey = "ibukigourd:table/header"

/** [TableLayoutScope.spanItem] 未给 key 时的 key 前缀。 */
private const val TableSpanKeyPrefix = "ibukigourd:table/span/"

/**
 * 一列的定义。
 *
 * @param width 列宽
 * @param alignment 单元格默认对齐
 * @param header 表头单元格；null = 本列没有表头内容
 * @param headerAlignment 表头单元格的对齐
 * @param cell 单元格内容
 */
private class TableColumnSpec<T>(
    val width: TableColumnWidth,
    val alignment: Alignment,
    val header: (@Composable TableCellScope.() -> Unit)?,
    val headerAlignment: Alignment,
    val cell: @Composable TableCellScope.(index: Int, item: T) -> Unit,
)

/** 表体的一行级条目：要么是整行内容，要么是一批用列渲染的数据行。 */
private sealed interface TableBodyEntry<T>

/** 不占列的整行。 */
private class TableSpanEntry<T>(
    val key: Any?,
    val content: @Composable () -> Unit,
) : TableBodyEntry<T>

/** 一批数据行：用**登记时刻**的列快照渲染，因此列声明写在后面的不会影响它。 */
private class TableRowsEntry<T>(
    val items: List<T>,
    val itemKey: ((item: T) -> Any)?,
    val columns: List<TableColumnSpec<T>>,
) : TableBodyEntry<T>

/**
 * 表定义（每次组合重建）：列、行级条目，以及各 `rows(...)` 块在惰性 item 序号空间里的位置。
 *
 * @param rowBlocks 可拖拽行（即 `rows(...)` 的行）的位置表；拖拽回调把它们换算成行序号
 */
private class TableDescription<T>(
    val columns: List<TableColumnSpec<T>>,
    val entries: List<TableBodyEntry<T>>,
    val rowBlocks: List<TableRowBlock>,
) {
    /** 是否至少有一列声明了表头内容。 */
    val hasHeader: Boolean get() = columns.any { it.header != null }
}

/**
 * 一个 `rows(...)` 块在惰性 item 序号空间里的位置：块内行号连续，一次减法就能换算。
 *
 * 惰性 item 序号里混着表头与 [TableLayoutScope.spanItem]，逐个 key 建映射的代价是 O(行数)，
 * 而拖拽每越过一行就会调用一次回调 —— 500 行时足以看到掉帧；块的起点是 O(块数) 的固定信息。
 *
 * @param firstItemIndex 该块首个 item 的惰性序号（表头与它前面的 `spanItem` 各占 1）
 * @param firstOrdinal 该块首个可拖拽行的序号（可拖拽行按登记顺序连续编号）
 * @param itemCount 该块的 item 数（等于它的数据行数）
 */
private class TableRowBlock(
    private val firstItemIndex: Int,
    private val firstOrdinal: Int,
    private val itemCount: Int,
) {
    /** 该 item 序号对应的行序号；不属于本块时为 null。 */
    fun ordinalAt(itemIndex: Int): Int? =
        if (itemIndex in firstItemIndex until firstItemIndex + itemCount) {
            firstOrdinal + (itemIndex - firstItemIndex)
        } else {
            null
        }
}

/**
 * [TableLayoutScope] 的收集器：把 DSL 调用记成列与行级条目，再交 [build] 校验。
 */
private class TableDescriptionBuilder<T> : TableLayoutScope<T> {

    private val columns = mutableListOf<TableColumnSpec<T>>()
    private val entries = mutableListOf<TableBodyEntry<T>>()

    override fun column(
        width: TableColumnWidth,
        alignment: Alignment,
        header: (@Composable TableCellScope.() -> Unit)?,
        headerAlignment: Alignment,
        cell: @Composable TableCellScope.(index: Int, item: T) -> Unit,
    ) {
        columns += TableColumnSpec(width, alignment, header, headerAlignment, cell)
    }

    override fun spanItem(key: Any?, content: @Composable () -> Unit) {
        entries += TableSpanEntry(key, content)
    }

    override fun rows(items: List<T>, key: ((item: T) -> Any)?) {
        entries += TableRowsEntry(items, key, columns.toList())
    }

    /**
     * 不改读**元素内容**（`entry.items` 的逐个读取会订阅列表变化，让整表在每次重排时重组一次），
     * 只读各块的长度。
     *
     * @param requireItemKey 是否强制 `rows(...)` 给出行 key（行拖拽依赖它）
     * @param headerInList 表头是否占惰性 item 序号 0（[LazyTableLayout] 钉住表头时表头在列表之外）
     */
    fun build(requireItemKey: Boolean, headerInList: Boolean): TableDescription<T> {
        val rowsEntries = entries.filterIsInstance<TableRowsEntry<T>>()
        require(rowsEntries.all { it.columns.isNotEmpty() }) {
            "TableLayout: at least one column must be declared before rows(...); call column(...) before rows(...)"
        }
        if (requireItemKey) {
            require(rowsEntries.all { it.itemKey != null }) {
                "TableLayout: a row key is required when onRowMove is enabled; provide key = { ... } to rows(...)"
            }
        }

        // 惰性 item 序号：表头（若声明）占 0，之后按登记顺序铺开（spanItem 占 1 个 item）
        var itemIndex = if (headerInList && columns.any { it.header != null }) 1 else 0
        var ordinal = 0
        val rowBlocks = ArrayList<TableRowBlock>(rowsEntries.size)
        entries.forEach { entry ->
            when (entry) {
                is TableSpanEntry -> itemIndex++
                is TableRowsEntry -> {
                    val count = entry.items.size
                    rowBlocks += TableRowBlock(itemIndex, ordinal, count)
                    itemIndex += count
                    ordinal += count
                }
            }
        }
        return TableDescription(columns.toList(), entries.toList(), rowBlocks)
    }
}

/** 列宽解析的最大轮数：每轮把被夹住的列排除，把余额交给剩下的弹性列。 */
private const val ColumnWidthResolvePasses = 4

/**
 * 把列宽声明解析成实际宽度：固定列取自身宽度；弹性列先按权重分剩余宽度，再逐列夹到
 * [TableColumnWidth.Fraction.min] / [TableColumnWidth.Fraction.max]，夹剩的余额交给仍然可变的弹性列继续分
 * —— 一行因此始终正好铺满可用宽度，列与表头也用同一批宽度，天然对齐。
 *
 * @param widths 各列声明，顺序即列顺序
 * @param available 整行可用宽度（含列间距）
 * @param gap 列间距
 */
private fun resolveColumnWidths(widths: List<TableColumnWidth>, available: Dp, gap: Dp): List<Dp> {
    val resolved = MutableList<Dp?>(widths.size) { null }
    widths.forEachIndexed { index, width ->
        if (width is TableColumnWidth.Fixed) resolved[index] = width.width
    }

    val totalGap = gap * (widths.size - 1).coerceAtLeast(0)
    var space = (available - resolved.filterNotNull().fold(0.dp, Dp::plus) - totalGap).coerceAtLeast(0.dp)
    var pending = widths.indices.filter { resolved[it] == null }

    repeat(ColumnWidthResolvePasses) {
        if (pending.isEmpty() || space <= 0.dp) return@repeat
        val weightSum = pending.sumOf { (widths[it] as TableColumnWidth.Fraction).weight.toDouble() }
        if (weightSum <= 0.0) {
            pending.forEach { resolved[it] = 0.dp }
            return@repeat
        }

        var used = 0.dp
        val next = mutableListOf<Int>()
        pending.forEach { index ->
            val fraction = widths[index] as TableColumnWidth.Fraction
            val want = space * (fraction.weight.toDouble() / weightSum).toFloat()
            val min = fraction.min.takeIf { it != Dp.Unspecified } ?: 0.dp
            val max = (fraction.max.takeIf { it != Dp.Unspecified } ?: Dp.Infinity).coerceAtLeast(min)
            val got = want.coerceIn(min, max)
            resolved[index] = got
            used += got
            // 没被夹住的列还能分下一轮的余额；被夹住的列已经吃满自己的上下限
            if (got == want) next += index
        }

        val leftover = space - used
        if (next.isEmpty() || leftover <= 0.dp) return@repeat
        pending = next
        space = leftover
    }

    // 兜底：下限合计超过可用宽度时（窗口很窄、下限又都不小）按比例压缩弹性列，
    // 否则整行会溢出、把尾列挤出表外
    val flexible = widths.indices.filter { widths[it] is TableColumnWidth.Fraction }
    val assigned = resolved.filterNotNull().fold(0.dp, Dp::plus)
    val overflow = assigned + totalGap - available
    if (overflow > 0.dp) {
        val flexibleTotal = flexible.fold(0.dp) { acc, index -> acc + (resolved[index] ?: 0.dp) }
        if (flexibleTotal > 0.dp) {
            val scale = ((flexibleTotal - overflow) / flexibleTotal).coerceAtLeast(0f)
            flexible.forEach { resolved[it] = (resolved[it] ?: 0.dp) * scale }
        }
    }

    return resolved.map { it ?: 0.dp }
}

/**
 * 表头行：用与 [TableRowContent] 同一批解析好的列宽，因此两者天然对齐。
 */
@Composable
private fun <T> TableHeaderRow(
    columns: List<TableColumnSpec<T>>,
    widths: List<Dp>,
    columnGap: Dp,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = Modifier.fillMaxWidth().then(modifier),
        horizontalArrangement = Arrangement.spacedBy(columnGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        columns.forEachIndexed { index, column ->
            Box(
                modifier = Modifier.width(widths[index]),
                contentAlignment = column.headerAlignment,
            ) {
                val header = column.header
                if (header != null) {
                    val scope = TableCellScopeImpl(
                        box = this,
                        dragHandleFactory = null,
                        isRowDragging = false,
                    )
                    header.invoke(scope)
                }
            }
        }
    }
}

/**
 * 一行数据：每格一个 `Box`，宽度取解析好的列宽、内容按列对齐；单元格作用域继承该 `Box` 的
 * [BoxScope]，因此内容可用 `Modifier.align(...)` 覆盖对齐。
 */
@Composable
private fun <T> TableRowContent(
    columns: List<TableColumnSpec<T>>,
    widths: List<Dp>,
    index: Int,
    item: T,
    columnGap: Dp,
    modifier: Modifier = Modifier,
    isRowDragging: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth().then(modifier),
        horizontalArrangement = Arrangement.spacedBy(columnGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        columns.forEachIndexed { columnIndex, column ->
            Box(
                modifier = Modifier.width(widths[columnIndex]),
                contentAlignment = column.alignment,
            ) {
                val scope = TableCellScopeImpl(
                    box = this,
                    dragHandleFactory = LocalTableDragHandle.current,
                    isRowDragging = isRowDragging,
                )
                column.cell.invoke(scope, index, item)
            }
        }
    }
}

/**
 * eager 表体：按登记顺序铺开 `spanItem` 与各批数据行。
 *
 * 数据行用 `key(...)` 绑定行 key，重排/增删时行内组合状态跟数据走。
 */
@Composable
private fun <T> TableBodyContent(
    description: TableDescription<T>,
    widths: List<Dp>,
    columnGap: Dp,
    rowModifier: @Composable (index: Int) -> Modifier,
) {
    description.entries.forEach { entry ->
        when (entry) {
            is TableSpanEntry -> entry.content()
            is TableRowsEntry -> {
                val itemKey = entry.itemKey
                entry.items.forEachIndexed { index, item ->
                    val row: @Composable () -> Unit = {
                        TableRowContent(
                            columns = entry.columns,
                            widths = widths,
                            index = index,
                            item = item,
                            columnGap = columnGap,
                            modifier = rowModifier(index),
                        )
                    }
                    val key = itemKey?.invoke(item)
                    if (key != null) key(key) { row() } else row()
                }
            }
        }
    }
}

/**
 * `ReorderableItem` 包装：把拖拽能力下发给单元格作用域。
 *
 * `reorderable` 库的 `Modifier.draggableHandle()` 只在 `ReorderableItem` 的内容作用域内可取，
 * 而单元格内容更靠内层，故把该作用域包成一个 [TableDragHandleFactory] 经 [LocalTableDragHandle]
 * 下发；对外只暴露 `Modifier.dragHandle()`，公开 API 不出现库的类型。
 *
 * @param enabled false 时该行不进入拖拽库的可重排集合（表头、`spanItem` 用）
 * @param animateItemModifier 条目的增删 / 位移动画修饰，透传给拖拽库的 `ReorderableItem`
 */
@Composable
private fun LazyItemScope.ReorderableTableItem(
    state: ReorderableLazyListState,
    itemKey: Any,
    enabled: Boolean,
    animateItemModifier: Modifier,
    content: @Composable (isDragging: Boolean) -> Unit,
) {
    ReorderableItem(
        state = state,
        key = itemKey,
        enabled = enabled,
        animateItemModifier = animateItemModifier,
    ) { isDragging ->
        val itemScope = this
        val factory = remember(itemScope) {
            TableDragHandleFactory { modifier, dragEnabled ->
                with(itemScope) { modifier.draggableHandle(enabled = dragEnabled) }
            }
        }
        CompositionLocalProvider(LocalTableDragHandle provides factory) {
            content(isDragging)
        }
    }
}

/** 拖拽手柄工厂：把库的作用域包起来，供 [TableCellScope.dragHandle] 调用。 */
private fun interface TableDragHandleFactory {
    fun create(modifier: Modifier, enabled: Boolean): Modifier
}

/** 当前行可用的拖拽手柄工厂；未接入拖拽的场合为 null。 */
private val LocalTableDragHandle = staticCompositionLocalOf<TableDragHandleFactory?> { null }

/** [TableCellScope] 实现：对齐能力直接委托给所在 `Box`，拖拽能力来自作用域下发的工厂。 */
private class TableCellScopeImpl(
    private val box: BoxScope,
    private val dragHandleFactory: TableDragHandleFactory?,
    override val isRowDragging: Boolean,
) : TableCellScope, BoxScope by box {

    override fun Modifier.dragHandle(enabled: Boolean): Modifier =
        dragHandleFactory?.create(this, enabled) ?: this
}

/**
 * 表格的排版缺省值。
 *
 * 表格是**应用级页面的排版量**（不随主题或资源包变化），因此不设 `ui_meta` 段，
 * 需要局部调整时在调用点覆盖 [TableLayout] / [LazyTableLayout] 的对应参数即可。
 */
object TableLayoutDefaults {

    /** 行间距。 */
    val RowGap: Dp = 2.dp

    /** 列间距。 */
    val ColumnGap: Dp = 12.dp
}
