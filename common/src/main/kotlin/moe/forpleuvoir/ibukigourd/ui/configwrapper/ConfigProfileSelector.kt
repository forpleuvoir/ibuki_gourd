package moe.forpleuvoir.ibukigourd.ui.configwrapper

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import moe.forpleuvoir.ibukigourd.config.profile.ConfigProfileScope
import moe.forpleuvoir.ibukigourd.config.profile.ProfileCreateChoice
import moe.forpleuvoir.ibukigourd.config.profile.ProfileCreateOptionEntry
import moe.forpleuvoir.ibukigourd.config.profile.ProfileSelection
import moe.forpleuvoir.ibukigourd.config.profile.ProfileStart
import moe.forpleuvoir.ibukigourd.config.profile.ProfileText
import moe.forpleuvoir.ibukigourd.lang.IGLang
import moe.forpleuvoir.ibukigourd.text.Translatable as igTranslatable
import moe.forpleuvoir.ibukigourd.ui.editdialog.RemoveConfirmButton
import moe.forpleuvoir.ibukigourd.ui.selector.SelectorItem
import moe.forpleuvoir.ibukigourd.ui.selector.SelectorTrigger
import moe.forpleuvoir.ibukigourd.ui.sokitsu.AlertDialog
import moe.forpleuvoir.ibukigourd.ui.sokitsu.Button
import moe.forpleuvoir.ibukigourd.ui.sokitsu.FlatButton
import moe.forpleuvoir.ibukigourd.ui.sokitsu.HorizontalDivider
import moe.forpleuvoir.ibukigourd.ui.sokitsu.Icon
import moe.forpleuvoir.ibukigourd.ui.sokitsu.Icons
import moe.forpleuvoir.ibukigourd.ui.sokitsu.RadioButton
import moe.forpleuvoir.ibukigourd.ui.sokitsu.RadioButtonDefaults
import moe.forpleuvoir.ibukigourd.ui.sokitsu.Text
import moe.forpleuvoir.ibukigourd.ui.sokitsu.TextField
import moe.forpleuvoir.ibukigourd.ui.sokitsu.VerticalFlatScroller
import moe.forpleuvoir.ibukigourd.ui.sokitsu.rememberScrollerAdapter
import moe.forpleuvoir.ibukigourd.ui.sokitsu.theme.LocalContentColor
import moe.forpleuvoir.ibukigourd.ui.sokitsu.tooltip.tooltip

/**
 * 配置界面左列底部的「当前配置」选择器：RadioButton 二选一 —— 全局 / 自定义。
 * 点击「自定义」弹档案选择对话框，确定后才切换。所有操作经 [ConfigProfileScope] 的挂起接口执行。
 */
@Composable
fun ConfigProfileSelector(scope: ConfigProfileScope, modifier: Modifier = Modifier) {
    var dialogVisible by remember(scope) { mutableStateOf(false) }
    val selection by scope.selection.collectAsState()
    val coroutineScope = rememberCoroutineScope()
    var actionError by remember(scope) { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(ConfigManagerDefaults.GroupSpacing),
    ) {
        HorizontalDivider()
        Text(IGLang.Profile.current)
        // 横向分段：全局 | 自定义（每段等宽铺满）
        StretchedRadioGroup(
            selected = if (selection is ProfileSelection.Global) 0 else 1,
            onSelect = { index ->
                actionError = null
                if (index == 0) {
                    coroutineScope.launch {
                        scope.selectGlobal().onFailure { actionError = it.message ?: it.toString() }
                    }
                } else {
                    coroutineScope.launch {
                        scope.refresh()
                        val names = scope.profileNames.value
                        val target = scope.lastProfileName?.takeIf { it in names } ?: names.firstOrNull()
                        if (target != null) {
                            scope.selectProfile(target).onFailure { actionError = it.message ?: it.toString() }
                        } else {
                            dialogVisible = true
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
            items = listOf(
                { Text(IGLang.Profile.global) },
                { Text(IGLang.Profile.custom) },
            ),
        )
        // 切到自定义后，下方动画展开选择档案的触发件（样式同 Selector，弹出仍是选择 dialog）
        val customName = (selection as? ProfileSelection.Custom)?.name
        var lastCustomName by remember(scope) { mutableStateOf(customName) }
        LaunchedEffect(customName) { if (customName != null) lastCustomName = customName }
        AnimatedVisibility(
            visible = customName != null,
            enter = fadeIn(tween(160)) + expandVertically(tween(160)),
            exit = fadeOut(tween(160)) + shrinkVertically(tween(160)),
        ) {
            SelectorTrigger(
                content = { Text(customName ?: lastCustomName.orEmpty()) },
                modifier = Modifier.fillMaxWidth(),
                expanded = dialogVisible,
                onClick = {
                    coroutineScope.launch { scope.refresh() }
                    dialogVisible = true
                },
            )
        }
        actionError?.let { Text(it) }
    }

    if (dialogVisible) {
        ProfileSelectDialog(scope = scope, onDismiss = { dialogVisible = false })
    }
}

@Composable
private fun ProfileSelectDialog(scope: ConfigProfileScope, onDismiss: () -> Unit) {
    var creating by remember(scope) { mutableStateOf(false) }
    val names by scope.profileNames.collectAsState()
    var highlighted by remember(scope) {
        mutableStateOf(
            (scope.selection.value as? ProfileSelection.Custom)?.name
                ?: scope.profileNames.value.firstOrNull()
        )
    }
    var error by remember(scope) { mutableStateOf<String?>(null) }
    val coroutineScope = rememberCoroutineScope()

    if (creating) {
        CreateProfileDialog(
            scope = scope,
            onCancel = {
                creating = false
                error = null
            },
            onCreated = { name, selectError ->
                highlighted = name
                creating = false
                error = selectError
            },
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(IGLang.Profile.dialogTitle) },
        confirmButton = {
            FlatButton(
                onClick = {
                    val name = highlighted ?: return@FlatButton
                    error = null
                    coroutineScope.launch {
                        scope.selectProfile(name)
                            .onSuccess { onDismiss() }
                            .onFailure { error = it.message ?: it.toString() }
                    }
                },
                enabled = highlighted != null,
            ) { Text(IGLang.Misc.confirm) }
        },
        dismissButton = {
            FlatButton(onClick = onDismiss) { Text(IGLang.Misc.cancel) }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.fillMaxWidth().heightIn(min = 160.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (names.isEmpty()) Text(IGLang.Profile.none)
                        names.forEach { name ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                SelectorItem(
                                    onClick = { highlighted = name },
                                    selected = highlighted == name,
                                    modifier = Modifier.weight(1f),
                                ) { Text(name) }
                                // 同行删除按钮：二次确认后删除该档案
                                RemoveConfirmButton(
                                    message = name,
                                    onConfirm = {
                                        error = null
                                        coroutineScope.launch {
                                            scope.deleteProfile(name)
                                                .onSuccess {
                                                    if (highlighted == name) {
                                                        highlighted = scope.profileNames.value.firstOrNull()
                                                    }
                                                }
                                                .onFailure { error = it.message ?: it.toString() }
                                        }
                                    },
                                )
                            }
                        }
                        // 给右下角浮动的新建按钮留出位置
                        Spacer(Modifier.height(48.dp))
                    }
                    // 浮动新建按钮：固定在列表右下角
                    Button(
                        onClick = {
                            coroutineScope.launch { scope.refresh() }
                            creating = true
                            error = null
                        },
                        modifier = Modifier.align(Alignment.BottomEnd).tooltip { Text(IGLang.Profile.create) },
                        contentPadding = ConfigControlDefaults.IconButtonPadding,
                    ) {
                        Icon(Icons.Add, scale = configIconScale())
                    }
                }
                error?.let { Text(it) }
            }
        },
    )
}

/**
 * 新建自定义档案弹窗：标题、固定底部按钮与可滚动表单分离。
 * 表单超出 420dp 高度时出现右侧细滚动条；取消与新建使用 [AlertDialog] 的按钮槽位。
 *
 * @param onCancel 取消回调（返回档案列表页）
 * @param onCreated 创建并切换成功回调，参数为新建的档案名与切换失败消息
 */
@Composable
private fun CreateProfileDialog(scope: ConfigProfileScope, onCancel: () -> Unit, onCreated: (String, String?) -> Unit) {
    val existing by scope.profileNames.collectAsState()
    val nameState = rememberTextFieldState()
    val optionEntries = remember(scope) { scope.createOptionEntries() }
    val formState = remember(scope, nameState) {
        CreateProfileFormState(
            existingFirst = existing.firstOrNull(),
            nameState = nameState,
            optionEntries = optionEntries,
        )
    }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val coroutineScope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!submitting) onCancel() },
        title = { Text(IGLang.Profile.createTitle) },
        confirmButton = {
            FlatButton(
                enabled = !submitting,
                onClick = {
                    val name = nameState.text.toString().trim()
                    val start = formState.resolveStart()
                    val choices = formState.resolveChoices()
                    error = null
                    coroutineScope.launch {
                        submitting = true
                        try {
                            val created = scope.createProfile(name, start, choices)
                            if (created.isFailure) {
                                error = created.exceptionOrNull()?.message ?: IGLang.Profile.createFailed.string
                                return@launch
                            }
                            val selected = scope.selectProfile(name)
                            onCreated(name, selected.exceptionOrNull()?.let { it.message ?: IGLang.Profile.switchFailed.string })
                        } finally {
                            submitting = false
                        }
                    }
                },
            ) { Text(IGLang.Profile.createAction) }
        },
        dismissButton = {
            FlatButton(onClick = onCancel, enabled = !submitting) { Text(IGLang.Misc.cancel) }
        },
        text = {
            CreateProfileForm(
                state = formState,
                existing = existing,
                error = error,
            )
        },
    )
}

/** 新建档案表单的可变输入与选项状态。 */
private class CreateProfileFormState(
    existingFirst: String?,
    val nameState: TextFieldState,
    val optionEntries: List<ProfileCreateOptionEntry>,
) {
    var source by mutableStateOf(StartSource.Defaults)
    var globalFull by mutableStateOf(false)
    var otherSource by mutableStateOf(existingFirst)
    var otherMerged by mutableStateOf(false)
    var pickingSource by mutableStateOf(false)
    val selectedOptions = mutableStateMapOf<String, String>()
    val selectedSources = mutableStateMapOf<String, ProfileSelection>()
    var pickingSourceFor by mutableStateOf<String?>(null)

    fun resolveStart(): ProfileStart = when (source) {
        StartSource.Defaults -> ProfileStart.Defaults
        StartSource.Global -> if (globalFull) ProfileStart.CopyGlobal else ProfileStart.Empty
        StartSource.Other -> otherSource?.let {
            if (otherMerged) ProfileStart.FromProfileMerged(it) else ProfileStart.FromProfileDelta(it)
        } ?: ProfileStart.Empty
    }

    fun resolveChoices(): Map<String, ProfileCreateChoice> = optionEntries.associate { entry ->
        val options = entry.group.options
        val option = options.firstOrNull { it.id == selectedOptions[entry.participantId] } ?: options.first()
        entry.participantId to ProfileCreateChoice(
            optionId = option.id,
            source = if (option.needsSource) selectedSources[entry.participantId] ?: ProfileSelection.Global else null,
        )
    }
}

/**
 * 新建自定义档案表单正文：名称、起始来源与各参与者的选项组。
 * 内容高度上限 420dp，超出时垂直滚动并由右侧 [VerticalFlatScroller] 呈现滚动条。
 */
@Composable
private fun CreateProfileForm(
    state: CreateProfileFormState,
    existing: List<String>,
    error: String?,
) {
    val scrollState = rememberScrollState()
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .heightIn(max = 420.dp)
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(IGLang.Profile.name)
            TextField(
                state = state.nameState,
                modifier = Modifier.fillMaxWidth(),
                hint = IGLang.Profile.nameHint,
                isError = error != null,
            )
            error?.let { Text(it) }
            Spacer(Modifier.height(4.dp))
            Text(IGLang.Profile.startFrom)
            // 起始来源：横向分段单选（等宽铺满）
            StretchedRadioGroup(
                selected = state.source.ordinal,
                onSelect = { index -> state.source = StartSource.entries[index] },
                modifier = Modifier.fillMaxWidth(),
                itemEnabled = { index -> index != StartSource.Other.ordinal || existing.isNotEmpty() },
                items = listOf(
                    { Text(IGLang.Profile.startDefaults) },
                    { Text(IGLang.Profile.startGlobal) },
                    { Text(IGLang.Profile.startOther) },
                ),
            )

            // 子选项：随大类切换淡入 / 上移
            AnimatedContent(
                targetState = state.source,
                modifier = Modifier.fillMaxWidth(),
                transitionSpec = {
                    val duration = 160
                    (fadeIn(tween(duration)) + slideInVertically(tween(duration)) { h -> -h / 4 }) togetherWith
                            (fadeOut(tween(duration)) + slideOutVertically(tween(duration)) { h -> h / 4 })
                },
                label = "profileStartOptions",
            ) { target ->
                when (target) {
                    StartSource.Defaults -> {}
                    StartSource.Global -> StretchedRadioGroup(
                        selected = if (state.globalFull) 1 else 0,
                        onSelect = { state.globalFull = it == 1 },
                        modifier = Modifier.fillMaxWidth(),
                        items = listOf(
                            { Text(IGLang.Profile.startEmpty) },
                            { Text(IGLang.Profile.startCopyGlobal) },
                        ),
                    )
                    StartSource.Other -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        // 源档案：选择器触发件，点开只读选择 dialog（只能选，不能新建 / 删除）
                        SelectorTrigger(
                            content = { Text(state.otherSource.orEmpty()) },
                            modifier = Modifier.fillMaxWidth(),
                            expanded = state.pickingSource,
                            onClick = { state.pickingSource = true },
                        )
                        // 复制方式：横向分段单选（等宽铺满）
                        StretchedRadioGroup(
                            selected = if (state.otherMerged) 1 else 0,
                            onSelect = { state.otherMerged = it == 1 },
                            modifier = Modifier.fillMaxWidth(),
                            items = listOf(
                                { Text(IGLang.Profile.startDelta) },
                                { Text(IGLang.Profile.startMerged) },
                            ),
                        )
                        if (state.pickingSource) {
                            ProfilePickDialog(
                                names = existing,
                                selected = state.otherSource,
                                onConfirm = {
                                    state.otherSource = it
                                    state.pickingSource = false
                                },
                                onDismiss = { state.pickingSource = false },
                            )
                        }
                    }
                }
            }

            if (state.optionEntries.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                HorizontalDivider()
            }
            // 每个声明了选项组的参与者：标题 + 互斥选项 + 需要时的来源选择
            state.optionEntries.forEach { entry ->
                val options = entry.group.options
                val selectedIndex = options.indexOfFirst { it.id == state.selectedOptions[entry.participantId] }
                    .let { if (it < 0) 0 else it }
                val selectedOption = options[selectedIndex]
                Spacer(Modifier.height(2.dp))
                ProfileTextContent(entry.group.title)
                StretchedRadioGroup(
                    selected = selectedIndex,
                    onSelect = { index -> state.selectedOptions[entry.participantId] = options[index].id },
                    modifier = Modifier.fillMaxWidth(),
                    items = options.map { opt -> { ProfileTextContent(opt.label) } },
                )
                AnimatedVisibility(
                    visible = selectedOption.needsSource,
                    enter = fadeIn(tween(160)) + expandVertically(tween(160)),
                    exit = fadeOut(tween(160)) + shrinkVertically(tween(160)),
                ) {
                    val currentSource = state.selectedSources[entry.participantId] ?: ProfileSelection.Global
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        SelectorTrigger(
                            content = { ProfileSelectionContent(currentSource) },
                            modifier = Modifier.fillMaxWidth(),
                            expanded = state.pickingSourceFor == entry.participantId,
                            onClick = { state.pickingSourceFor = entry.participantId },
                        )
                        if (state.pickingSourceFor == entry.participantId) {
                            ProfileSourcePickDialog(
                                names = existing,
                                selected = currentSource,
                                onConfirm = {
                                    state.selectedSources[entry.participantId] = it
                                    state.pickingSourceFor = null
                                },
                                onDismiss = { state.pickingSourceFor = null },
                            )
                        }
                    }
                }
            }
        }
        VerticalFlatScroller(
            adapter = rememberScrollerAdapter(scrollState),
            modifier = Modifier.fillMaxHeight(),
            autoHide = true,
            autoFade = true,
        )
    }
}

/** 选择来源档案的只读 dialog：只允许选中某个已有档案，不能新建 / 删除。 */
@Composable
private fun ProfilePickDialog(
    names: List<String>,
    selected: String?,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var highlighted by remember { mutableStateOf(selected ?: names.firstOrNull()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(IGLang.Profile.dialogTitle) },
        confirmButton = {
            FlatButton(
                onClick = { highlighted?.let(onConfirm) },
                enabled = highlighted != null,
            ) { Text(IGLang.Misc.confirm) }
        },
        dismissButton = {
            FlatButton(onClick = onDismiss) { Text(IGLang.Misc.cancel) }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                names.forEach { name ->
                    SelectorItem(
                        onClick = { highlighted = name },
                        selected = highlighted == name,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(name) }
                }
            }
        },
    )
}

/** 选择参与者选项来源的只读 dialog：全局 + 已有档案。 */
@Composable
private fun ProfileSourcePickDialog(
    names: List<String>,
    selected: ProfileSelection,
    onConfirm: (ProfileSelection) -> Unit,
    onDismiss: () -> Unit,
) {
    var highlighted by remember { mutableStateOf(selected) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(IGLang.Profile.sourceTitle) },
        confirmButton = {
            FlatButton(onClick = { onConfirm(highlighted) }) { Text(IGLang.Misc.confirm) }
        },
        dismissButton = {
            FlatButton(onClick = onDismiss) { Text(IGLang.Misc.cancel) }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SelectorItem(
                    onClick = { highlighted = ProfileSelection.Global },
                    selected = highlighted == ProfileSelection.Global,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(IGLang.Profile.global) }
                names.forEach { name ->
                    val selection = ProfileSelection.Custom(name)
                    SelectorItem(
                        onClick = { highlighted = selection },
                        selected = highlighted == selection,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(name) }
                }
            }
        },
    )
}

/** 渲染参与者声明的文案。 */
@Composable
private fun ProfileTextContent(text: ProfileText) {
    when (text) {
        is ProfileText.Literal -> Text(text.text)
        is ProfileText.Translatable -> Text(igTranslatable(text.key, null, *text.args.toTypedArray()))
    }
}

/** 渲染参与者选项的来源。 */
@Composable
private fun ProfileSelectionContent(selection: ProfileSelection) {
    when (selection) {
        ProfileSelection.Global -> Text(IGLang.Profile.global)
        is ProfileSelection.Custom -> Text(selection.name)
    }
}

/**
 * 满宽横向分段单选：全宽按段数均分（每段等宽）；选中段不可再点。
 *
 * @param selected 选中段下标，null = 全不选
 * @param onSelect 点击某段回调其下标
 * @param modifier 作用于整行
 * @param itemEnabled 各段是否可交互
 * @param items 各段内容，按顺序编号（决定分段纹理 left / center / right）
 */
@Composable
private fun StretchedRadioGroup(
    selected: Int?,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    itemEnabled: (Int) -> Boolean = { true },
    items: List<@Composable () -> Unit>,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(RadioButtonDefaults.spacing),
    ) {
        items.forEachIndexed { index, item ->
            val optionSelected = selected == index
            RadioButton(
                selected = optionSelected,
                onSelect = { onSelect(index) },
                index = index,
                count = items.size,
                enabled = itemEnabled(index),
                modifier = Modifier.weight(1f),
            ) {
                AnimatedRadioOptionContent(selected = optionSelected) { item() }
            }
        }
    }
}

/** 分段选项内容：选中切换时内容色与缩放平滑过渡。 */
@Composable
private fun AnimatedRadioOptionContent(selected: Boolean, content: @Composable () -> Unit) {
    val targetColor = LocalContentColor.current
    val color by animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(180),
        label = "profileOptionColor",
    )
    val scale by animateFloatAsState(
        targetValue = if (selected) 0.96f else 1f,
        animationSpec = tween(180),
        label = "profileOptionScale",
    )
    CompositionLocalProvider(LocalContentColor provides color) {
        Box(
            modifier = Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        ) {
            content()
        }
    }
}

private enum class StartSource { Defaults, Global, Other }
