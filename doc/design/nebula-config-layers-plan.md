# nebula 配置分层能力 · 实施计划书

> 交给 nebula 仓库的执行 agent。目标版本 **nebula 0.5.0**。
> 执行仓库：`D:\Develop\workspace\kotlin\nebula`（`master`，工作区干净，`nebulaVersion = 0.4.0`）。
> 需求来源：IbukiGourd 需要「MOD 全局配置 + 当前服务器/存档专属配置」的覆盖与继承，但**本库只提供通用原语，不提供任何领域概念**。

---

## 0. 工作方式（先读这段）

- **构建/测试**：nebula 是独立 Gradle 工程，直接用 `./gradlew build`、`./gradlew :nebula-config:test`（与 ibuki_gourd 仓库的「只能用 IDE MCP」规则不同，本仓库 AGENTS.md 明确允许 gradle）。
- **提交**：按 `nebula/AGENTS.md:141-151`。**不得自行 `git commit` / `push` / `tag`**；把提交信息草稿交给用户确认后再动。
- **版本号**：只在 S3 最后一步改 `gradle/libs.versions.toml` 的 `nebulaVersion`（0.4.0 → 0.5.0），并同样要用户确认。
- **风格**：中文注释，只描述当前代码的技术事实（行为、参数含义、取值/单位、边界与回落），不写改动缘由、不写与其他实现对比。Kotlin 2.4.0 / JVM 25 / `-Xexplicit-context-arguments`。
- **AGENTS.md 已过时**：`nebula/AGENTS.md:7` 写 Kotlin 2.3.21 / JVM 21，实际是 2.4.0 / JVM 25；`:nebula-config` 章节还列着不存在的 `ConfigString`/`ConfigNumber`/`ConfigJavaEnum`。以代码为准，S3 顺手修正该章节。

---

## 1. 目标

让 `ConfigManager` 能同时挂载**多个有序的配置来源（层）**，并具备：

1. 解析：节点生效值 = 层栈自高向低第一个提供了该 path 的值，否则 `defaultValue`。
2. 溯源：能查询某节点的值来自哪一层（`ValueOrigin`）。
3. 稀疏读写：能只序列化/反序列化被某层覆盖的节点。
4. 按层脏标记与按层保存。
5. 写入目标可切换；可把某节点「升格」到指定层（写该层 + 从其上所有层摘除）。

## 2. 非目标（硬边界，违反即失败）

| 禁止 | 原因 |
|---|---|
| 引入 `profile` / `global` / `server` / `save` / `档案` / `全局` 等任何领域词 | 库必须对 20 个消费方通用 |
| 假设层数 = 2、或内建「默认写最上层」策略 | 层数由消费方决定，写目标必须显式设置 |
| 内建层的显示名 / 标签 | 库只回 `key`，标签由消费方映射 |
| 改动 `SerializeElement` / `Codec` / 各 `*Dialect` 的既有语义 | 与本需求无关，风险外溢 |
| 改动 `publish*` / ShadowJar / 仓库凭据配置 | 与本需求无关 |
| 修改 0.4.0 已有公开签名的语义（除第 7 节列出的 3 处） | 20 个消费方零改动是硬要求 |

## 3. 现状锚点（已核实，可直接引用）

`nebula-config/src/main/kotlin/moe/forpleuvoir/nebula/config/`：

| 事实 | 位置 |
|---|---|
| 节点值是权威单值，无「来源」概念 | `ConfigItem.kt:18-40` |
| `setValue` → `notifyChange` → `root?.markSavable()` + observers | `ConfigItem.kt:35-40`, `ConfigItem.kt:62-65` |
| 脏标记是 `ConfigManager` 的单 bit | `ConfigManager.kt:35-46` |
| `save()` 只跑组件 `onSave`；`forceSave()` 跑 `onForcedSave` | `ConfigManager.kt:48-64` |
| 组序列化 = 逐 child 全量拼对象 | `ConfigGroup.kt:66-75` |
| 组反序列化：缺 key → `markSavable()` + `fieldMissing` 上报 | `ConfigGroup.kt:77-104`（关键：`:84-96`） |
| `path` = 名字点连接 | `ConfigNode.kt:38-43` |
| `LocalConfig` = 一个 manager ↔ 一个文件，读写全量 | `manager/component/LocalConfig.kt:17-36` |
| 组件钩子：`beginInit`/`finishInit`/`onSave`/`onForcedSave`/`onLoad` | `manager/component/ConfigManagerComponent.kt:5-18` |
| 持久化只有 `wrapFileName`/`encode`/`decode` | `persistence/ConfigPersistence.kt:5-12` |
| 原子写（tmp + rename） | `util/ConfigUtil.kt:33-61` |
| `ConfigList` 覆写 `configValue` 的 setter → `setValue` → 就地改 `buffer` | `item/ConfigList.kt:29-45` |
| `ConfigMap` 同上 | `item/ConfigMap.kt:29-43` |
| `ConfigKeybind` 覆写 `configValue` 属性 | `item/ConfigKeybind.kt:88`（在 ibuki_gourd 仓库，仅供理解消费方用法） |
| `SerializeObject` 是 `LinkedHashMap` 委托的 `SequencedMap`，有 `deepCopy()` | `nebula-serialization/.../base/SerializeObject.kt:24-42` |
| `SerializeElement.deepCopy()` | `nebula-serialization/.../base/SerializeElement.kt:25` |
| YAML 注释按 dotted path 注入 | `nebula-serialization/.../yaml/YamlCommentedEncoder.kt:13-23` |

**结论：`applyResolved` 这类新 hook 不需要**——`ConfigList` / `ConfigMap` / `ConfigKeybind` 已经覆写了 `configValue` 的 setter 或 `setValue`，多态分发天然存在，解析时直接调 `node.setValue(v)` 即可（见 `ConfigList.kt:29-45`、`ConfigMap.kt:29-43`）。

## 4. 不变量（实现时逐条对照）

1. **无层即旧行为**：`sources` 为空时，`setValue` 直接改值、单 bit 脏标记、`LocalConfig` 全量读写——与 0.4.0 逐字节一致。所有新逻辑必须挂在 `sources.isNotEmpty()` 之后。
2. **层拥有文档**：每层持有内存中的 `SerializeObject` 文档；`put`/`remove` 只改这份文档。写盘 = 把文档编码后交给 `ConfigPersistence`。
3. **「层文档里有没有这个 path」是唯一事实**：不引入任何「节点属于哪层」的第二份元数据。
4. **写入即覆盖**：`setValue` 在 `writeTarget` 层 `put(path, node.serialization())`，然后应用新值。
5. **`inherit` 是唯一回落动作**：从指定层 `remove(path)`，再解析该节点。不做「与下层相同就自动剪枝」。
6. **解析只通知真变了的节点**：解析阶段抑制脏标记；`setValue` 自带的相等判断负责跳过未变节点。
7. **解析期间不递归解析**：`resolve()` 中 observer 若再 `setValue`，允许写入层文档并应用值，但**不**触发嵌套 `resolve()`，记录一条 warn。
8. **`origin` 只由「层文档里有没有这个 path」决定**，与 `writePolicy` 无关。
9. **写入恒 `put`，不做值比较**：条目只由 `inherit()` 移除。`storage` 只决定「首次载入时是否用下层解析值补全全量」，不影响写入、解析、`origin` 任何一环。
10. **挂起只用于 IO**：`resolve` / `promote` / `materialize` / `inherit*` / `clearLayer` 非挂起；只有 `saveDirty()` 与 `ConfigSource.load/save` 挂起。
11. **`origin` 变化也必须通知**：`resolve()` 结束时，对「值未变但 `origin` 变了」的节点补发一次 `notifyChange`。否则「本层条目被摘除、值恰好与下层相同」时消费方的 UI 不会刷新（它订阅的是值通知）。

## 5. API 草案

### 5.1 新增文件 `config/source/ConfigSource.kt`

```kotlin
package moe.forpleuvoir.nebula.config.source

interface ConfigSource {
    /** 层标识，由消费方定义含义；库只要求栈内唯一。 */
    val key: String

    /** 该层是否允许写入；只读层不可作为 writeTarget。 */
    val writable: Boolean

    /** 内存文档；null 表示该层尚未载入或不存在。 */
    val document: SerializeObject?

    /** 内存文档相对持久化介质是否有未写回的变更。 */
    val dirty: Boolean

    /** 从介质载入并替换内存文档；介质不存在时视为空文档且不视为失败。 */
    suspend fun load(): Result<Unit>

    /** 把内存文档写回介质。 */
    suspend fun save(): Result<Unit>

    fun markDirty()

    fun markClean()
}
```

- **不依赖 `ConfigManager`**：文件名与目录由消费方给出，库不从 `manager.name` 推导任何路径。
- **加载生命周期**：`document == null` 表示未载入，按空层处理；`resolve()` 只读内存、**不触发加载**；载入只由 host 组件调 `load()`。
- **`key` 唯一**：`push` 遇到重复 key 抛 `IllegalArgumentException`。
- **节点名不含 `.`**：`ConfigGroup.addConfig` 增加 `require(!child.name.contains('.'))`，因为 path 以 `.` 分段。

路径辅助（同文件，extension，按 `.` 分段，复用 `ConfigNode.path` 的格式）：

```kotlin
fun ConfigSource.containsPath(path: String): Boolean
fun ConfigSource.getPath(path: String): SerializeElement?
fun ConfigSource.putPath(path: String, value: SerializeElement)
fun ConfigSource.removePath(path: String): Boolean
```

### 5.2 新增文件 `config/source/ConfigSourceStack.kt`

```kotlin
class ConfigSourceStack {
    /** 高 → 低。 */
    val sources: List<ConfigSource>
    fun push(source: ConfigSource, index: Int = 0)
    fun remove(key: String): ConfigSource?
    operator fun get(key: String): ConfigSource?
    /** 从高到低第一个提供该 path 的层；跳过未载入（`document == null`）的层，只读层照常参与。 */
    fun providerOf(path: String): ConfigSource?
    /** 写入目标；null 表示未设置。 */
    var writeTarget: ConfigSource?
}
```

### 5.3 新增文件 `config/ValueOrigin.kt`

```kotlin
sealed interface ValueOrigin {
    data object Default : ValueOrigin
    data class From(val key: String) : ValueOrigin
}
```

### 5.4 `ConfigManager` 增量（`config/ConfigManager.kt`）

```kotlin
val sources: ConfigSourceStack

/** 解析全树：逐节点按 path 取最高命中层的值，否则 defaultValue。无层时直接返回。纯内存操作，非挂起。 */
fun resolve()

/** 只写脏层。涉及 IO，唯一必须挂起的写入入口。 */
suspend fun saveDirty()

/** 原子：把节点写到 to，并从 to 之上的每一层摘除同一 path，最后解析一次。 */
fun promote(node: ConfigNode, to: ConfigSource)

/** 按层查询脏状态；无层时退化为原有的单 bit 语义。 */
fun savable(key: String): Boolean

/** 解析期间为 no-op。 */
fun markSavable()
```

### 5.5 `Config` 增量（`config/ConfigItem.kt`）

```kotlin
/** 当前生效值来自哪一层；无层或无人提供时为 Default。 */
val Config<*>.origin: ValueOrigin

/** 从指定层摘除本节点的覆盖；from 为 null 时从所有层摘除。摘除后立即解析该节点。 */
fun Config<*>.inherit(from: ConfigSource? = null)

/** 批量版本：逐个摘除后只解析一次。 */
fun ConfigGroup.inheritAll(from: ConfigSource?)

/** 清空整层的全部覆盖（等价于「重置这个源」）。 */
fun ConfigManager.clearLayer(source: ConfigSource)
```

### 5.6 稀疏序列化（`config/ConfigGroup.kt` + `config/util/ConfigPaths.kt`）

```kotlin
enum class DeserializeMode { Strict, Partial }

/** Partial：缺 key 静默跳过，不上报 fieldMissing、不置脏。 */
fun ConfigGroup.deserialization(data: SerializeElement, mode: DeserializeMode)

/** 只序列化给定节点，按 path 拼成嵌套对象。 */
fun ConfigGroup.serializationOf(vararg nodes: ConfigNode): SerializeElement

```

> 不需要额外的导出 API：某一层的稀疏文档就是 `source.document`，直接取用。

### 5.7 层的存储形态（`config/source/ConfigLayerStorage.kt`）

```kotlin
enum class ConfigLayerStorage {
    /** 全量基线：创建/载入时用「该层之下的解析值」补全所有节点。 */
    Full,
    /** 稀疏累积：从空文档开始，只保留被写入过的节点。 */
    Sparse,
}
```

`ConfigSource` 增加 `val storage: ConfigLayerStorage`（默认 `Sparse`，不隐式写盘）。

**写入行为与存储形态无关**：`setValue` 恒 `putPath`，条目**只**由 `inherit()` 摘除。

**不做任何值比较**：与下层完全相同的值也照样写入。条目存在 = 该节点被本层钉住，下层以后怎么改都不影响它。

**`origin` 只由「层文档里有没有这个 path」决定**，与 `storage` 无关。

**取消覆盖只能显式发生**：`inherit(node, from)`。不提供任何「值相等即视为跟随」的隐式推断——「值恰好相同」与「钉死为同一值」在语义上是两件事。

**`Full` 的补全**：`fun ConfigManager.materialize(layer: ConfigSource, missingOnly: Boolean = true)`。

补全的取值**必须是该层之下的解析结果**（跳过该层及其之上各层），否则会把上层的覆盖值污染进全量层；最低层的全量层等价于用 `defaultValue` 补全。

**`Sparse` 层不调用 `materialize`**：文档从空开始，只累积写入过的节点。

**冗余是可接受且必要的**：`Sparse` 层允许出现与下层完全相同的条目，这是「我在本层设过它」的唯一事实记录。

**`Config.setValue` 签名不变**（不引入 `force` 之类的逃逸参数）。

### 5.8 回落到下层（恢复全局）

三个动作语义不同，不能互相替代：

| 动作 | API | 语义 | 文件影响 |
|---|---|---|---|
| 恢复默认值 | `node.resetDefault()`（既有，**语义不变**） | 值改为代码里的 `defaultValue`，经正常写入路径落到 `writeTarget` 层 | 该层写入一条条目（可能等于默认值） |
| **恢复全局 / 回落到下层** | `node.inherit(from)` | 只从 `from` 层摘除该 path，值回落到下层或 `defaultValue` | 该层删掉一条 |
| 清空整层 | `manager.clearLayer(source)` | 清空该层文档，全树重新解析 | 该层文件被删除 |

**批量必须只解析一次**：`resolving = true` → 逐个 `removePath` → `resolving = false` → 一次 `resolve()`。解析内部靠 `setValue` 的相等判断跳过未变节点，不会重复通知。

**空文档即删文件**：`Sparse` 层在 `save()` 时若文档为空，删除该文件而不是写 `{}`；`Full` 层不适用（空文档会被 `materialize` 重新补全）。

**挂起边界**：`resolve` / `promote` / `materialize` / `inherit*` / `clearLayer` 全部是纯内存操作，**非挂起**，可在 GUI 回调与 observer 里直接调用；只有 `saveDirty()` 与 `ConfigSource.load/save` 涉及 IO。

**GUI 接线（消费方实现，一行判断）**：

```kotlin
fun resetAction(node: Config<*>) =
    if ((node.origin as? ValueOrigin.From)?.key == scope.key) node.inherit(scope)  // 恢复全局
    else node.resetDefault()                                                      // 恢复默认值
```

即「一个 Reset 按钮，两段语义」：本层有覆盖就回落，没有就回到代码默认值。

**不得提供隐式回落**：值等于下层不等于跟随，只有 `inherit` 会移除条目。

### 5.9 生命周期与失败语义

- **解码失败 fail-soft**：`resolve()` 中某层 element 解码失败 → 记 `exceptionHandler.onDeserializationException`，**继续向下一层找**；全部失败则**保留当前值**（不 `resetDefault()`，避免坏数据把用户配置清空）。
- **`saveDirty()` 不抛**：单层写盘失败 → 该层保持 dirty、记录错误、继续写其他层；返回 `Map<String, Throwable>` 失败表。
- **`promote` 边界**：`to` 已是最低层时无摘除；节点不在任何层时仅 `put` 后解析一次。
- **`resolve()` 重入**：解析期间 observer 内的 `setValue` 写入层文档并应用值，但不触发嵌套解析，记一条 warn（见 §4 不变量 7）。
- **线程**：脏集合读写 `@Synchronized`；`resolve()` / `saveDirty()` 由调用方串行化，S2 不引入新的并发模型。

## 6. 分步计划

### S1 — 稀疏读写（不碰值模型，可独立交付）

**范围**：只加序列化/反序列化能力，`Config`/`ConfigManager` 的值语义一行不改。

**改动**

1. 新增 `nebula-config/.../config/util/ConfigPaths.kt`：`getPath`/`putPath`/`removePath`/`containsPath`（按 `.` 分段，空段报错）。
2. 新增 `nebula-config/.../config/DeserializeMode.kt`。
3. `ConfigGroup.kt`：加 `deserialization(data, mode)` 重载；`Strict` 走现有逻辑不变，`Partial` 分支在缺 key 时**直接跳过**（不 `markSavable`、不调 `onDeserializationException`）；`Partial` 下「key 存在但值为 `SerializeNull`」仍按存在处理。
4. `ConfigGroup.kt`：加 `serializationOf(vararg nodes)`，用 `path` 反推嵌套 `SerializeObject`（保序，复用 `SerializeObject.build`）。
5. `ConfigManager.kt`：加 `documentOf(source)`（S2 前可先只实现「由层文档 + `flat` 交集拼出」的版本）。

**验收**

- `./gradlew :nebula-config:test` 通过；0.4.0 现有测试 `ConfigMetaTest` 不改一行仍通过。
- 新增测试 `SparseSerdeTest`（见 §8）。

### S2 — 层与解析

**范围**：`ConfigSource` / 栈 / `origin` / `writeTarget` / `resolve` / 按层脏 / `promote` / `inherit`。

**改动**

1. 新增 `config/source/{ConfigSource,ConfigSourceStack,LocalFileSource,InMemorySource}.kt`。`LocalFileSource(fileName: String, dir: () -> Path, persistence: () -> ConfigPersistence)`——文件名由消费方给，库不从 `manager.name` 推导；复用 `ConfigUtil.configFile` / `writeToFile` / `readFileToString`。
2. `ConfigManager.kt`：加 `sources`、`writeTarget`、`resolve()`、`saveDirty()`、`promote()`、`savable(key)`、`resolving` 标志；`markSavable()` 改为「`resolving` 时 no-op；有层时标 `writeTarget` 脏；无层时维持单 bit」。
3. `ConfigItem.kt`：加 `origin` 与 `inherit()`。`origin` 实现 = `sources.providerOf(path)` 命中则 `From(key)`，否则 `Default`；**无层时恒为 `Default`**。
4. `ConfigManager.init()` 不改；`resolve()` 不依赖组件，可直接调用。
5. 新增 `config/source/ConfigLayerStorage.kt`；`ConfigSource` 加 `storage`；`LocalFileSource` / `InMemorySource` 构造参数默认 `Sparse`。
6. `ConfigManager.materialize(layer, missingOnly = true)`：取值用「该层之下的解析结果」，见 §5.7。
7. `resolve()` 记录每个节点解析前的 `origin`，结束后对「值未变、`origin` 变」的节点补发 `notifyChange`；补发期间 `resolving = true`，不得置脏。

**关键实现约束**

- `resolve()` 只遍历叶子节点：`flat.filterIsInstance<Config<*>>()`（跳过 `ConfigGroup`，否则会重复递归）。
- `resolve()` 命中层 → `node.deserialization(element)`；未命中 → `node.resetDefault()`。两者都已带「值未变则跳过」语义。
- `promote()` 事务边界：进入时 `resolving = true`，完成 `put` + 逐层 `removePath` 后再 `resolving = false`，然后对该节点解析一次。
- 分层模式下 `writeTarget == null` 且 `writable` 校验失败时：**`setValue` 抛 `IllegalStateException`**（快速失败，避免静默写丢）。需要「只存内存」的消费方应显式挂 `InMemorySource`。

**验收**

- `./gradlew :nebula-config:test` 通过；现有测试仍不改一行通过。
- 新增测试 `ConfigLayerTest`（见 §8）。

### S3 — 组件、可变值与文档

**改动**

1. 新增 `config/manager/component/ConfigSourceHost.kt`（`ConfigManagerComponent` 实现）：`beginInit` 挂载层并 `load()`；`onLoad` = `resolve()`；`onSave` = `saveDirty()`；`onForcedSave` = 全部层 `save()`。
2. 可变值类型回归验证：`ConfigList` / `ConfigMap` / `ConfigKeybind` 在 `resolve()` 下必须走就地更新（引用保持有效），并补测试。**如发现需要新 hook 才能保证引用不变，先 `hand_back` 报告，不要擅自改这些类的公开签名。**
3. 修正 `nebula/AGENTS.md` 的 `:nebula-config` 章节（按实际代码重写条目，补 `config/source/` 与新 API），并把 `技术栈` 的 Kotlin/JVM 版本改对。
4. 版本号：`gradle/libs.versions.toml` 的 `nebulaVersion` → `0.5.0`（需用户确认）。

**验收**

- `./gradlew build` 通过。
- 新增测试 `ConfigSourceHostTest`（见 §8）。

## 7. 允许的三处既有语义变更（其余一律不许）

1. `ConfigManager.markSavable()`：有层时改为「标记 `writeTarget` 层脏」，无层时维持单 bit。
2. `ConfigManager.savable()`：新增 `savable(key)` 重载；无参版本无层时行为不变。
3. `ConfigGroup.deserialization(data)`：保持不变（等价 `Strict`），只新增重载。

## 8. 测试计划（JUnit 5，`nebula-config/src/test/kotlin/`）

测试必须使用 `@TempDir`，**不要复用** `TestConfigs` 的 `./build/config` 目录，避免与现有测试互相踩踏。

| 测试类 | 用例 |
|---|---|
| `SparseSerdeTest` | ① `Partial` 缺 key 静默且不置脏 ② `Strict` 缺 key 仍上报 ③ `serializationOf` 只含指定节点且嵌套结构正确 ④ 稀疏往返（序列化→反序列化→值一致） ⑤ `SerializeNull` 与缺 key 的区别 |
| `ConfigLayerTest` | ① 两层覆盖：高层的值赢 ② 摘除高层后回落到低层 ③ 两层都无 → `defaultValue` ④ `origin` 三态正确 ⑤ 移除整层后全部回落 ⑥ `promote` 后高层的 path 被摘除、低层有值 ⑦ 按层脏：改高层只脏高层 ⑧ 无层时行为与 0.4.0 一致（同一份文档两种模式比对） ⑨ `Full` 层 `materialize` 补全缺失节点 ⑩ `Sparse` 层写入与下层相同的值**仍保留条目**，且下层之后变化不影响该节点 ⑪ `materialize` 只用该层之下的值补全（上层的覆盖值不得被写进全量层） ⑫ `inherit` 后回落到下层 ⑬ `inheritAll` 批量回落只触发一次解析 ⑭ `clearLayer` 后全树回落到下层且该层文件被删除 ⑮ `resetDefault` 在分层模式下写入一条等于默认值的条目（与 `inherit` 行为可区分） ⑯ 值未变但 `origin` 从 `From(scope)` 变为 `From(global)` 时 observer 被触发一次 ⑰ `origin` 变化的补发通知不置脏 |
| `ConfigSourceHostTest` | ① 组件 `beginInit` 后 `document` 非空 ② `onLoad` 触发解析 ③ `onSave` 只写脏层 ④ 层目录不存在时自动创建 |

## 9. 风险与停止条件

**必须在以下情况 `hand_back`，不要自行决定：**

1. 发现 `ConfigList` / `ConfigMap` / `ConfigKeybind` 的就地更新无法通过 `setValue` 保证（需要改它们的公开签名）。
2. 发现必须给 `ConfigNode` / `ConfigGroup` 的现有方法加必填参数才能实现（会破坏 20 个消费方）。
3. `SerializationException` / `DeserializationException` 的现有传播路径无法容纳 `Partial` 模式。
4. 任何需要改动 `nebula-serialization` 公开语义才能完成的情况。

**已知风险（可接受，按方案处理）**：

- `resolve()` 与 `AutoSave` 的并发：S2 不引入新并发模型，`resolve()` / `saveDirty()` 由调用方串行化；脏集合读写加 `@Synchronized`。
- 层文档是内存唯一事实，进程崩溃会丢掉未 `saveDirty()` 的编辑——与 0.4.0 的 `LocalConfig` 风险等级相同。

## 10. 交付报告格式

每个 S 完成后回报：

```
status: ready | hand_back | blocked | failed
summary: 一句话
files: 改动文件清单（新增/修改）
tests: ./gradlew 实际命令 + 结果（通过数/失败数）
deviations: 与计划不一致之处及原因（没有就写 none）
open: 需要人决定的问题（没有就写 none）
```

## 11. 顺序与依赖

`S1 → S2 → S3` 严格串行。S1 完成且测试通过后再开 S2；S2 的 `documentOf` 依赖 S1 的 `ConfigPaths`。

消费侧（IbukiGourd）接入不在本计划范围：nebula 发布到 mavenLocal 后，由 ibuki_gourd 侧把 `libs.versions.toml` 的 `nebula` 提到 0.5.0 再接线。