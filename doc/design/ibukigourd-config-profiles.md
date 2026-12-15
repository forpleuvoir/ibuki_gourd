# IbukiGourd 多档案配置 · 实装设计（v6：全局 + 自定义档案，无自动选择）

> 依赖 nebula 0.5.0：`ConfigSourceStack` / `LocalFileSource` / `ConfigLayerStorage` / `origin` / `inherit` / `materialize` / `saveDirty`。
> v6：只保留 **全局** 与 **自定义档案**；去掉「当前作用域」与所有自动选择/按世界切换。

## 1. 模型

每个 `ConfigManager` 的栈：`[global]`，或选中了某自定义档案时 `[profile:<name>, global]`。

| 当前配置 | 栈 | 写入目标 |
|---|---|---|
| 全局 | `[global]` | `global` |
| 自定义：X | `[profile:X, global]` | `profile:X` |

- 全局层永远在栈底（Full 全量；就是现有 `config/<modId>/<manager>.yml`，零迁移）。
- 选中档案时：档案里**有**的项覆盖全局；**没有**的项继承全局。
- 无「当前作用域」、无 scope 身份、无进入/离开世界事件、无按世界记忆。

## 2. 选中状态（全局唯一一个值）

`config/<modId>/selected-profile.txt` 一行 token：

```
global             ← 默认（启动未选过时）
profile:PvP
```

- 启动读它恢复；token 指向的档案已不存在 → 回退 `global`。
- 切换选择时即写。

## 3. 选择器 UI（左列底部 / 红框处）

`ConfigManagerWrapper` 左列改 `Column { ConfigGroupList(weight 1f); ConfigProfileSelector() }`。

```
当前配置
  ( ) 全局
  ( ) 自定义          ← 点击弹 dialog（列表 + 新建/删除），确定才切换
```

- 当前为自定义时，label 下小字显示档案名（`自定义：PvP`）；再点「自定义」可换档案。
- 全局 → 只挂 global、写 global；自定义 → 挂该档案、写该档案。

## 4. 自定义档案内容与「新建」向导

### 4.1 增量 / 全量 = 文档里有哪些项（不是档案的类型）

| 形态 | 文档内容 | 行为 |
|---|---|---|
| **增量** | 只有被写过的节点 | 没写的项**继承全局**；改全局会跟着变 |
| **全量** | 所有叶子节点都有一条 | 全部**钉死**；改全局不影响它 |

之后对当前档案的编辑就是 `setValue` → 写进该档案文档（增量的项变多，仍在同一份文档里）。

### 4.2 新建自定义档案：起始来源 × 子选项

| 起始来源 | 子选项 | 写入新档案的文档 |
|---|---|---|
| **默认值** | 无 | 每个叶子节点 = 各自的 `defaultValue`（全量） |
| **全局** | 空档案 | 空文档 `{}`（全部继承全局） |
| **全局** | 全量复制 | 把全局层文档整份复制（全量钉住当前全局值） |
| **其他档案** | 增量 | 只复制源档案文档里已有的条目 |
| **其他档案** | 全部 | 复制源档案的**生效值**（源档案 ∪ 全局 合并后的全部叶子节点，全量） |

### 4.3 向导（dialog 内）

```
新建自定义档案
  名称:   [________]
  起始来源: ( ) 默认值   ( ) 全局   ( ) 其他档案 ▾ [源档案]
  ── 按来源显示子选项 ──
    全局:      ( ) 空档案    ( ) 全量复制全局配置
    其他档案:  ( ) 增量（只复制该档案的条目）  ( ) 全部（合并全局后的生效值）
    默认值:    无子选项（全量写入默认值）
[取消]  [创建]
```

- 创建后**立即选中**新档案（推荐 N2）。
- 名称校验：非空、转义后不与已有重名。
- 创建对全部 `ClientModConfigHandler.managers` 各写一份（`profiles/<name>/<manager>.yml`）。

## 5. 存储布局

```
config/<modId>/<manager>.yml                    ← 全局（Full 全量；现有文件）
config/<modId>/profiles/<name>/<manager>.yml     ← 自定义档案（增量或全量，由内容决定）
config/<modId>/selected-profile.txt              ← 选中的档案（global | profile:<name>）
```

- 名字转义：非 `[A-Za-z0-9._-]` → `_`。
- **目录即注册表**：`profiles/<name>/` 目录存在 = 档案存在（哪怕文档为空）。
- 档案文档为空且 storage=Sparse 时 nebula 保存会删文件，但目录保留。

## 6. 切换时序

```
select(target)
  ├─ manager.saveDirty()                 // 旧层未写盘改动
  ├─ sources.remove(旧覆盖层 key)
  ├─ target=Global → writeTarget = global
  ├─ target=Profile(X) → load 档案 source → push(index 0) → writeTarget = 它
  ├─ manager.resolve()
  └─ 写 selected-profile.txt
```

## 7. 删除 / 回退 / 单节点回落

- 删除当前选中的档案 → 删 `profiles/<name>/` 目录 → 回退 `global` → 写 token。
- 启动读 token：档案目录不存在 → 回退 `global`。
- 单节点回落全局：`inherit(node, profileSource)`（可选：reset 修饰键按住时触发，见 reset-ui 文档）。

## 8. 不变的部分

- 启动：`manager.load()` → `manager.materialize(globalSource, missingOnly = true)` → `saveDirty()`（全局全量文件补全）。
- 顺带修：`ServerModConfigHandler.initManager` 先 clear 再遍历同一 map 的 bug；`ServerModConfigManager` 构造期读 `lateinit server`；`init(server)` 每建服重复 `init()`。
- 服务端本轮**不接入**全局/档案模型（保持现有单文件行为），仅修上述缺陷。

## 9. v5 → v6 砍掉了什么

| 砍掉 | 说明 |
|---|---|
| 「当前作用域」选项与 scope 身份 | 不再按服务器/存档自动建目录 |
| 进入/离开世界事件 + mixin + 控制器钩子 | 不需要 |
| `scopes/` 目录、按世界记忆、回退规则 | 不需要 |
| 选择器出现条件（无 scope 时禁用等） | 不分场景，永远显示 `全局 | 自定义` |

## 10. 改动清单

| 文件 | 改动 |
|---|---|
| `config/ModConfigManager.kt` | `localFileConfig` → `configSourceHost(globalSource)`；`globalSource: LocalFileSource(key="global", storage=Full)` |
| `config/ClientModConfigManager.kt` | `profilesDir` / `selected-profile.txt` 路径 |
| `config/profile/ConfigProfile.kt`（新） | token、名字转义、初始内容构建（默认值 / 全局 / 其他档案 增量·全部） |
| `config/profile/ClientConfigProfiles.kt`（新） | 当前选择状态 + 切换/删除/回退 + `selected-profile.txt` 读写 + 创建 |
| `config/ClientModConfigHandler.kt` | materialize + 接控制器 |
| `ui/configwrapper/ConfigManagerWrapper.kt` | 左列 Column：列表(weight 1f) + 底部选择器 |
| `ui/configwrapper/ConfigProfileSelector.kt`（新） | RadioButton `全局 | 自定义` + 选择 dialog + 新建向导 |
| `ui/configwrapper/ConfigRowWrapper.kt` | （可选）reset 修饰键 |
| `lang/IGLang.kt` + 语言文件 | 文案 |

## 11. 待拍板

| # | 问题 | 推荐 |
|---|---|---|
| N1 | 新建后立即选中新档案 | 是 |
| N2 | 删除/重命名：第一版只做删除 | 是 |
| N3 | 是否保留 reset 修饰键（按住 → 从当前档案摘除该节点 = 回落全局） | 保留 |
| N4 | 第一版是否显示每项 origin 来源标记 | 不做 |
| N5 | 服务端本轮不动（只修 bug） | 是 |