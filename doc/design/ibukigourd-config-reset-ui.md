# IbukiGourd 配置重置入口（分层模式 · 修饰键版）

> **不改任何 UI 视觉**：图标、尺寸、位置、旋转动画全部不动。只加一条配置项、一段 hint 文案、一个行为分派。
> 依赖 nebula 0.5.0 的 `ValueOrigin` / `inherit`（见 `doc/design/nebula-config-layers-plan.md`）。

## 1. 交互定义

| 操作 | 结果 |
|---|---|
| 点重置按钮 | `resetDefault()` —— 值回到代码里的默认值，并在当前层写入一条条目 |
| **按住修饰键**点重置按钮 | `inherit(node, 当前层)` —— 删掉当前层里这个节点，值回落到全局 |

两种结果在文件层面完全不同（写一条 vs 删一条），所以必须能区分，不能靠「值是否相等」推断。

## 2. 新增配置项（`IGConfig.Gui`）

紧跟 `quickActionKeyCode` / `hideActionKeyCode`（`mod/config/IGConfig.kt:137-142`）之后加：

```kotlin
/** 重置为全局值：按住此键点击重置按钮时，删除当前层的覆盖而不是写入默认值。 */
val resetToGlobalKeyCode by configKeyCode("reset_to_global_key_code", Keyboard.LEFT_SHIFT)
```

- 默认值与 `quickActionKeyCode` 相同是**刻意**的：沿用「按住 = 更强动作」这一既有约定；两者语义独立、可分别修改。
- 配置项落在 `Gui` 组下，现有配置页会自动出这一行，无需改 GUI 代码。

## 3. 复用既有输入设施（不新增机制）

| 设施 | 位置 |
|---|---|
| `rememberKeyPressedState(keyCode): Boolean` | `ui/util/InputState.kt:75-76` |
| `rememberQuickActionState()`（同一实现的现成包装） | `ui/util/InputState.kt:83-84` |
| 非 Composable 场景的 `InputHandler.wasKeyPressed(keyCode)` | 由 `isQuickAction` / `isHideAction`（`:19-23`）使用 |

键盘与鼠标键码通用，无需额外事件注册。

## 4. `ResetButton` 改造（`ui/configwrapper/ConfigRowWrapper.kt:281-312`）

```kotlin
@Composable
fun ResetButton(resettable: Resettable, scope: ConfigSource? = null, onReset: () -> Unit = {}) {
    val modifierDown = rememberKeyPressedState(IGConfig.Gui.resetToGlobalKeyCode)
    val overridden = scope != null &&
        (resettable as? Config<*>)?.let { (it.origin as? ValueOrigin.From)?.key == scope.key } == true
    val isDefault by resettable.asDefaultState()

    IconButton(
        onClick = {
            if (modifierDown) (resettable as? Config<*>)?.inherit(scope) else resettable.resetDefault()
            onReset()
            /* 旋转动画保持现状 */
        },
        enabled = if (modifierDown) overridden else !isDefault,
    ) { /* 图标与 tooltip 见下，视觉不变 */ }
}
```

要点：

- `enabled` 随修饰键切换：按住时看「本层有没有覆盖」，松开时看「值是不是默认值」。这样按住 Shift 时如果没东西可恢复，按钮会立刻变灰，用户马上明白。
- `inherit` / `resetDefault` 都是**非挂起**调用，直接在点击回调里执行。
- 旧调用点 `ConfigRowWrapper.kt:166` 只需多传一个 `scope`；无层时传 `null` → 行为与当前版本逐字节一致。
- tooltip 加一行 hint（见 §5），其余文案与图标不动。

## 5. 文案（`IGLang.Misc`）

| key | zh_CN |
|---|---|
| `misc.reset` | 恢复默认值（既有 key，文案不变） |
| `misc.reset_hold_hint` | 按住 %s：恢复全局 |

tooltip 由一行变两行：`恢复默认值` + `按住 Shift：恢复全局`。键名取 `KeyCode` 的既有显示名，改键后自动跟随。这是唯一的文案改动，不涉及样式。

## 6. 为什么不用「动态文案 / 双按钮」

| 方案 | 问题 |
|---|---|
| 按钮文案随状态切换（恢复全局 / 恢复默认值） | 文案会跳变；且必须在 `origin` 变化但值未变时刷新，对通知机制要求更高 |
| 拆成两个按钮 | 明确违反「不改 UI 样式」 |
| **修饰键（本方案）** | 文案恒定、视觉零改动、行为可发现（hint 一行） |

## 7. 验收

1. 不按修饰键点重置 → 值回到代码默认值，当前层写入一条条目。
2. 按住修饰键点重置（本层有覆盖）→ 该条目从文件消失，值回落到全局。
3. 按住修饰键但本层无覆盖 → 按钮禁用；松开后按值恢复可用态。
4. 全局 X=5、存档 X=5、代码默认 3：不按 Shift 可用（写入 3）；按住 Shift 可用（删条目）。两种操作结果不同，可区分。
5. 无层（`scope = null`）→ 无论是否按住都是 `resetDefault()`，可用态 = `!isDefault`，与当前版本一致。
6. 把 `reset_to_global_key_code` 改成 Ctrl 后立即生效（无需重启界面）。

## 8. 依赖的 nebula 侧要求

1. `Config<*>.origin` 与 `Config<*>.inherit(from)`。
2. **值未变但 `origin` 变化时也通知一次**（nebula 计划 §4 不变量 11）。否则验收 2 之后按钮的可用态不会从「可用」变「禁用」——因为值本身没变，`observe` 不触发。

## 9. 本版不做

- 分组级「本组恢复全局」（`group.inheritAll(scope)`）与整层「重置本服务器配置」（`manager.clearLayer(scope)`）：入口与确认流程未定，等行内按钮稳定后再做。