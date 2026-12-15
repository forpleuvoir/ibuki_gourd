# nebula 0.5.0 交付评审（给 IbukiGourd 侧）

> 评审对象：`D:\Develop\workspace\kotlin\nebula` 工作区当前内容 + `docs/nebula-0.5.0-for-ibuki-gourd.md`
> 评审日期：本轮会话。

## 0. 验证结果（独立复核）

- nebula 仓库：`master`，**改动尚未提交**（12 个已修改文件 + `config/source/`、`config/util/ConfigPaths.kt`、5 个新测试、`docs/` 为 untracked）；`gradle/libs.versions.toml` 的 `nebulaVersion = 0.5.0`。
- mavenLocal 已有 `nebula-0.5.0.jar` 与 sources jar。
- 我在 nebula 仓库执行 `gradlew.bat :nebula-config:test`：**BUILD SUCCESSFUL**，6 个测试类共 **58** 个用例全过：
  `ConfigMetaTest 3` / `ValueModelTest 12` / `ConfigLayerTest 24` / `ConfigLayerComplexTest 10` / `ConfigSourceHostTest 6` / `LocalFileConfigTest 3`。
- 结论：实现主体与设计一致（`ConfigSource` / `ConfigSourceStack` / `ConfigSourceHost` / `ValueOrigin` / `inherit` / `promote` / `clearLayer` / `materialize` / `ConfigLayerStorage` 全部到位，`resolve` / `saveDirty` / `origin` 变更补通知 / 失败语义按计划实现）。

## 1. 必须处理的发现

### 1.1 文档 §5.2 的层优先级说明写反了（文档 bug）

- 代码：`ConfigSourceHost.beginInit()` 是 `layers.forEach { manager.sources.push(it) }`（`ConfigSourceHost.kt:19-21`），`push` 默认 `index = 0`（`ConfigSourceStack.kt:24-28`）→ 后传的层插到最前 → **最后一个参数优先级最高**。
- 文档 §5.2 写「按传入顺序依次 push，先传的优先级更高」——反了。
- 文档自己的示例（`base` 先、`scope` 后）按实际代码才是对的（scope 覆盖 base）；照那句说明会接反。
- 处置：改文档这句话，或在 `beginInit` 里倒序 push 让「先传优先」成立。**二者选一，但要和示例、测试对齐**（`ConfigSourceHostTest` 只测了单层，没锁住多参数顺序）。

### 1.2 写目标被上层遮蔽时，节点值与层栈不一致（真 bug，ig 会踩）

场景：`sources = [scope, base]`（scope 高）、`writeTarget = base`（用户选择「写到全局」）、scope 已有该项。

`Config.setValue(v)`（`ConfigItem.kt:75-81`）→ `store(v)` 改内存值 → `notifyChange()` → `onValueChanged` 把 v 写进 base 文档并标脏 → `notifiedOrigin = origin`（此时 `origin` = `From("scope")`）→ 广播 observers（带 v）。

结果：`getValue()` 返回 v、`origin` 说来自 scope、scope 文档里还是旧值；**直到下一次 `resolve()` 才回到 scope 的值**。按约定应为「纯写：base 文档写进去，但生效值不变」。

- 这是 ig 明确要用的路径（用户可选「写当前档案」或「写全局」）。
- 测试未覆盖：`ConfigLayerTest` 里 `writeTarget` 只设过最上层（`high`），没有「writeTarget 低于提供者」的用例。
- 建议：`setValue` 结束时保证「节点值 == 生效值」——写层后若 `sources.providerOf(path) !== writeTarget` 则 `resolveNode(node)` 拉回生效值（且只广播一次正确值）；或直接拒绝写入并抛。二选一，写进文档并补测试。

### 1.3 `ConfigSourceHost.beginInit` 不幂等，`manager.init()` 二次调用会抛

- `beginInit` 无条件 `push`；`push` 遇重复 key 抛 `IllegalArgumentException`（`ConfigSourceStack.kt:25-26`）。
- ig 的 `ServerModConfigHandler.initManager(server)` 挂在 `ServerLifecycleEvent.Starting`（`MinecraftServerMixin` 构造期触发）——**集成服务器每开一个存档都新建 MinecraftServer、再触发一次 Starting** → `manager.init(server)` → `ConfigManager.init()` → `beginInit` → 第二次 push 同 key → 抛。
- 目前 ig 没有 `ServerModConfigManager` 子类所以没炸；服务端配置一接层就立刻踩。
- 建议：`beginInit` 做幂等（同 key 已挂则跳过/替换），或在 `ConfigSourceHost` 内记录已挂载。

## 2. 次要项（记录，不阻塞）

- `promote(node, to)`：`to.document == null` 时由 `putPath` 抛 `IllegalStateException("...not loaded")`；未校验 `node.root === this`。
- `inherit(from)` / `clearLayer(source)`：未校验 `from` / `source` 是否在本栈（传外来 source 也会被摘除/清空）。
- `materialize(layer)`：未校验 `layer.writable`。
- `Full` 层不会被自动补全：需要在 `load()` 之后由消费方调 `manager.materialize(layer)`，否则空的全量层会一直空到首次保存写出 `{}`。
- `origin` 每次读取都走 `providerOf`（遍历层 + 解析 path），无缓存；UI 高频读取需注意成本。
- `resolve()` 结束会为「origin 从 Default 变 From(base) 但值未变」的所有节点补发一次 observers（启动时全量触发一轮）——设计如此，ig 侧 observer 多为 apply 全局默认值，安全。

## 3. 与计划书的偏差

- 计划 §5.6 的 `DeserializeMode.Partial`、组级 `serializationOf`、`documentOf`、`SerializeObject.merge` **未交付**；被「resolve 时逐节点 `deserializeValue`」取代。功能上更直接，计划书那节已作废。
- 计划承诺「加性、20 消费方零改动」**未成立**：本版是破坏性的（`configValue`、子类 `setValue` 覆写点被移除/final，`LocalConfig` 更名）。已知 pin 0.4.0 的只有 ig 与 `baka_dungeon`；其余消费方 pin 在 0.1.6/0.2.31，不升级不受影响。

## 4. ig 侧迁移面（编译不过的仅 3 个文件 + 版本号）

| 文件 | 改动 |
|---|---|
| `gradle/libs.versions.toml` | `nebula = "0.4.0"` → `"0.5.0"` |
| `config/ModConfigManager.kt` | `localConfig` → `localFileConfig`（import + 调用） |
| `config/item/ConfigKeyBind.kt` | `ConfigKeybind` / `ConfigToggleKeybind` 改成新值模型（`getValue` / `store` / `serializationOf` / `deserializeValue`） |
| `config/item/ConfigVector.kt` | 去掉 `valueEquals` 与 `setValue` 覆写，改用 `normalizer = ValueNormalizer.Custom(clamp)` |

迁移时两个坑：

1. **双通知/双写层**：`Keybind.setFrom` 会通知它自己的 observers（`Keybind.kt:235-241`），而 ig 的 `ConfigKeybind.init()` 注册了 `getValue().observe { notifyChange() }`（`ConfigKeyBind.kt:83-85`）。新模型 `Config.setValue` 是 final：`store(v)` 之后基类还会再调一次 `notifyChange()` → 一次赋值触发两次 `onValueChanged`（写层两遍 + 广播两遍）。迁移时 `store` 必须做「静默拷贝」（不触发 Keybind 自身通知），或拆掉那条 observer 改由基类统一发布——并写测试锁住「只通知一次」。
2. **`deserializeValue` 必须返回新对象**、不碰节点状态：Keybind 解码用「`Keybind(defaultValue)` 建临时实例 → 反序列化 → 返回」。`Keybind` 与 `ToggleKeybind` 都有 `equals/hashCode`（`Keybind.kt:290/306`；`ConfigKeyBind.kt:53-67`），`equality` 用 `ValueEquality.Structural` 即可。
---

## 5. 复核（第二轮，nebula 侧修复后）

**结论：1.1 / 1.2 / 1.3 与次要校验均已修复，可接受。**

- 重新执行 `gradlew.bat :nebula-config:test`：**BUILD SUCCESSFUL**，6 类 **63** 用例 0 失败（ConfigLayerTest 27、ConfigSourceHostTest 8、ConfigLayerComplexTest 10、ValueModelTest 12、ConfigMetaTest 3、LocalFileConfigTest 3）。
- mavenLocal 的 `nebula-0.5.0.jar` 已更新（21:59，820,613 B），与源码一致。

逐项复核：

| 项 | 复核结果 |
|---|---|
| 1.1 优先级 | 文档 §5.2/§5.6 已改为「后传入的层优先级更高」；`ConfigSourceHostTest.testLastLayerArgumentHasHighestPriority` 锁住 `(base, scope, top) → [top, scope, base]`、`top` 生效 |
| 1.2 遮蔽写 | `setValue` 分层路径改为：`normalizer` → 相等早退 → `requireWritable` → `serializationOf(v)`（失败上报且值不变）→ `publishWrite`（写 `writeTarget` + 标脏）→ `resolveNode` 按层栈定生效值。阴影时：层文档写入、`dirty = true`、`origin` 仍是上层、**0 次广播**；`inherit(上层)` 后才回落并广播一次（`ConfigLayerTest.kt:598-626` 锁住）。容器 mutator：就地改 → `notifyChange` → `publishCurrent` → `resolveNode` 回落到生效值并**只广播一次该值**（`:629-649` 锁住，`seen == [[1]]`、base 文档为 `[1,2]`）。`notifyStamp` 保证解析路径已广播时不重复广播 |
| 1.3 幂等 | `beginInit`：同 key 同实例跳过，否则 `remove(key)` 再 `push`；`testBeginInitIsIdempotent` 连调两次 `init()` 栈仍为 `[scope, base]`、值 7 |
| 次要校验 | `promote` 校验 `node.root === this`；`inherit`/`inheritAll(from)`/`clearLayer`/`materialize` 校验层在栈内；`materialize` 校验 `writable`（`ConfigLayerTest.kt:652-668` 锁住）|
| 文档 | §3.1 补充「值对象自带 observer 不要在 Config observer 里再调 notifyChange，否则双写层/双广播」；§5.2/§5.3/§5.7 已同步 |

### 5.1 复核后仍存的两处小观察（不阻塞）

1. **mutator 路径序列化失败时不再广播**：`notifyChange(value)`（分层）→ `publishCurrent` 序列化抛异常 → 上报并返回 false → 直接 return。此时容器内存已被就地改过（脏标记与层文档未动），但 observer 收不到通知。legacy（无层）路径不受影响。极罕见（容器序列化失败），是否让 observer 仍收到一次或回滚内存由 nebula 侧定。
2. **`beginInit` 只替换部分实例时顺序会倒置**：若某次调用是「低优先级层换新实例、高优先级层沿用旧实例」（如 `host(baseNew, scopeSame)`），`baseNew` 会被 push 到 index 0 盖过 `scope`。`ConfigSourceHost` 持有固定 list，正常用法（整组同实例重复 init，或整组新实例）顺序正确；要彻底可改为按 `layers` 顺序重建栈。

### 5.2 仓库状态提醒

nebula 仓库的 0.5.0 改动仍未提交（`git status` 为 12 个 modified + 多个 untracked，含 `docs/` 与 5 个测试文件）；提交/打 tag 按 nebula 的规矩需用户确认。