package moe.forpleuvoir.ibukigourd.ui.configwrapper

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import moe.forpleuvoir.ibukigourd.config.profile.ClientConfigProfiles
import moe.forpleuvoir.ibukigourd.config.profile.ProfileSelection
import moe.forpleuvoir.ibukigourd.config.profile.ProfileStart
import moe.forpleuvoir.ibukigourd.lang.IGLang
import moe.forpleuvoir.ibukigourd.ui.sokitsu.AlertDialog
import moe.forpleuvoir.ibukigourd.ui.sokitsu.FlatButton
import moe.forpleuvoir.ibukigourd.ui.sokitsu.HorizontalDivider
import moe.forpleuvoir.ibukigourd.ui.sokitsu.RadioButton
import moe.forpleuvoir.ibukigourd.ui.sokitsu.SimpleAlertDialog
import moe.forpleuvoir.ibukigourd.ui.sokitsu.Text
import moe.forpleuvoir.ibukigourd.ui.sokitsu.TextField

/**
 * 配置界面左列底部的「当前配置」选择器：RadioButton 三选二 —— 全局 / 自定义。
 * 点击「自定义」弹出档案选择对话框，确定后才切换。
 */
@Composable
fun ConfigProfileSelector(modifier: Modifier = Modifier) {
    var dialogVisible by remember { mutableStateOf(false) }
    val selection = ClientConfigProfiles.selection

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(ConfigManagerDefaults.GroupSpacing),
    ) {
        HorizontalDivider()
        Text(IGLang.Profile.current)
        RadioButton(
            selected = selection is ProfileSelection.Global,
            onSelect = { ClientConfigProfiles.selectGlobal() },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(IGLang.Profile.global) }
        RadioButton(
            selected = selection is ProfileSelection.Custom,
            onSelect = {
                ClientConfigProfiles.refresh()
                dialogVisible = true
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(IGLang.Profile.custom) }
        if (selection is ProfileSelection.Custom) {
            Text(IGLang.Profile.customSelected(selection.name))
        }
    }

    if (dialogVisible) {
        ProfileSelectDialog(onDismiss = { dialogVisible = false })
    }
}

@Composable
private fun ProfileSelectDialog(onDismiss: () -> Unit) {
    var creating by remember { mutableStateOf(false) }
    var highlighted by remember {
        mutableStateOf(
            (ClientConfigProfiles.selection as? ProfileSelection.Custom)?.name
                ?: ClientConfigProfiles.profileNames.firstOrNull()
        )
    }
    var pendingDelete by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (creating) IGLang.Profile.create else IGLang.Profile.dialogTitle) },
        confirmButton = {
            if (!creating) {
                FlatButton(
                    onClick = {
                        highlighted?.let { ClientConfigProfiles.selectProfile(it) }
                        onDismiss()
                    },
                    enabled = highlighted != null,
                ) { Text(IGLang.Misc.confirm) }
            }
        },
        dismissButton = {
            if (!creating) {
                FlatButton(onClick = onDismiss) { Text(IGLang.Misc.cancel) }
            }
        },
        text = {
            if (creating) {
                CreateProfileForm(onCreated = { onDismiss() })
            } else {
                val names = ClientConfigProfiles.profileNames
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (names.isEmpty()) {
                        Text(IGLang.Profile.none)
                    }
                    names.forEach { name ->
                        RadioButton(
                            selected = highlighted == name,
                            onSelect = { highlighted = name },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(name) }
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FlatButton(onClick = { creating = true }) { Text(IGLang.Profile.create) }
                        FlatButton(
                            onClick = { pendingDelete = highlighted },
                            enabled = highlighted != null,
                        ) { Text(IGLang.Profile.remove) }
                    }
                }
            }
        },
    )

    pendingDelete?.let { name ->
        SimpleAlertDialog(
            onDismissRequest = { pendingDelete = null },
            onConfirmRequest = {
                ClientConfigProfiles.deleteProfile(name)
                pendingDelete = null
                if (highlighted == name) highlighted = ClientConfigProfiles.profileNames.firstOrNull()
                true
            },
            title = { Text(IGLang.Profile.removeConfirm(name)) },
        )
    }
}

/** 新建自定义档案：名称 + 起始来源（默认值 / 全局 / 其他档案）及来源子选项。 */
@Composable
private fun CreateProfileForm(onCreated: () -> Unit) {
    val nameState = rememberTextFieldState()
    var source by remember { mutableStateOf(StartSource.Defaults) }
    var globalFull by remember { mutableStateOf(false) }
    var otherSource by remember { mutableStateOf(ClientConfigProfiles.profileNames.firstOrNull()) }
    var otherMerged by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val existing = ClientConfigProfiles.profileNames

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(IGLang.Profile.name)
        TextField(
            state = nameState,
            modifier = Modifier.fillMaxWidth(),
            hint = IGLang.Profile.nameHint,
            isError = failed,
        )
        Spacer(Modifier.height(4.dp))
        Text(IGLang.Profile.startFrom)
        RadioButton(
            selected = source == StartSource.Defaults,
            onSelect = { source = StartSource.Defaults },
        ) { Text(IGLang.Profile.startDefaults) }
        RadioButton(
            selected = source == StartSource.Global,
            onSelect = { source = StartSource.Global },
        ) { Text(IGLang.Profile.startGlobal) }
        RadioButton(
            selected = source == StartSource.Other,
            onSelect = { source = StartSource.Other },
            enabled = existing.isNotEmpty(),
        ) { Text(IGLang.Profile.startOther) }

        when (source) {
            StartSource.Defaults -> {}
            StartSource.Global -> {
                RadioButton(selected = !globalFull, onSelect = { globalFull = false }) {
                    Text(IGLang.Profile.startEmpty)
                }
                RadioButton(selected = globalFull, onSelect = { globalFull = true }) {
                    Text(IGLang.Profile.startCopyGlobal)
                }
            }
            StartSource.Other -> {
                existing.forEach { name ->
                    RadioButton(selected = otherSource == name, onSelect = { otherSource = name }) {
                        Text(name)
                    }
                }
                RadioButton(selected = !otherMerged, onSelect = { otherMerged = false }) {
                    Text(IGLang.Profile.startDelta)
                }
                RadioButton(selected = otherMerged, onSelect = { otherMerged = true }) {
                    Text(IGLang.Profile.startMerged)
                }
            }
        }

        if (failed) Text(IGLang.Profile.invalidName)
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FlatButton(onClick = {
                val start = when (source) {
                    StartSource.Defaults -> ProfileStart.Defaults
                    StartSource.Global -> if (globalFull) ProfileStart.CopyGlobal else ProfileStart.Empty
                    StartSource.Other -> otherSource?.let {
                        if (otherMerged) ProfileStart.FromProfileMerged(it) else ProfileStart.FromProfileDelta(it)
                    } ?: ProfileStart.Empty
                }
                val ok = ClientConfigProfiles.createProfile(nameState.text.toString(), start)
                failed = !ok
                if (ok) onCreated()
            }) { Text(IGLang.Profile.create) }
        }
    }
}

private enum class StartSource { Defaults, Global, Other }
