# IbukiGourd 1.2.0 配置改动总结（给 hs）

> 日期：2026-12-16。已发布到本地 Maven 仓库（mavenLocal）。
> 范围：nebula 0.5.0 升级（配置值模型 + 分层 API）、IbukiGourd 多档案配置（全局层 + 自定义档案）、配置界面改动。
> 设计细节见同目录：`ibukigourd-config-profiles.md`、`nebula-0.5.0-review.md`、`ibukigourd-config-reset-ui.md`。

## 1. 坐标与版本

- 版本号 `1.2.0`（`gradle.properties`）。本地产物（`~/.m2/repository/moe/forpleuvoir/`）：
  - `moe.forpleuvoir:ibukigourd-common-26.3:1.2.0`
  - `moe.forpleuvoir:ibukigourd-fabric-26.3:1.2.0`
  - `moe.forpleuvoir:ibukigourd-neoforge-26.3:1.2.0`
- 依赖库 **nebula 升到 0.5.0**：`moe.forpleuvoir:nebula:0.5.0`（含 `nebula-common` / `nebula-config` / `nebula-event` / `nebula-serialization` 0.5.0 本地已发布，加载器构件里已内嵌）。
  升级 IG 必须同时把 nebula 升 0.5.0（0.4.0 不兼容）。
- 接入方式不变：`repositories { mavenLocal() }` + 原坐标换 `1.2.0`。

## 2. nebula 0.5.0：配置值模型（破坏性，先看）

- `LocalConfig` 更名 `LocalFileConfig`；`localConfig(...)` → `localFileConfig(...)`（`Path` 与 `() -> Path` 两个重载）。
- `Config<C>` 改为实现四个成员：`getValue(): C`、`store(value: C)`、`serializationOf(value: C): SerializeElement`、`deserializeValue(e): C`；
  `setValue` 是 final（规范化 → 相等早退 → 分层写入 → resolve → 广播）。
  - 旧写法（`configValue`、覆写 `setValue` / `valueEquals` / `serialization` / `deserialization`）已移除，自写 `Config` 子类需按上述四成员改写。
  - `ConfigItem(name, defaultValue, serde, equality = …, normalizer = …)` 可直接用。
- 新增 `ValueEquality`（`Structural` / `Identity` / `OrderedMap` / `Custom`）与 `ValueNormalizer`（`None` / `Clamp` / `Custom`）；`ConfigRange` 改用 Clamp normalizer。
- `resetDefault()` = `setValue(defaultValue)`（值已相等则 no-op）。
- `ConfigGroup.addConfig` 拒绝名字含 `.`。
- `ConfigNode` / `ConfigGroup`（`children` / `flat` / `path` / 翻译等）基本不变。

## 3. nebula 0.5.0：分层 API（多档案的基础，可直接用）

- `ConfigSource`：`key` / `writable` / `document` / `dirty` / `storage` / `suspend load()` / `suspend save()` / `markDirty()` / `markClean()`。
  - `LocalFileSource(key, fileName, dir: () -> Path, persistence: () -> ConfigPersistence, writable = true, storage = Sparse)`
  - `InMemorySource(...)`；`ConfigLayerStorage.Full` / `Sparse`。
- `ConfigSourceStack`：`sources`（高 → 低）、`push(source, index = 0)`、`remove(key)`、`get(key)`、`providerOf(path)`、`writeTarget`（必须栈内且可写）。
- `ConfigSourceHost(manager, layers)` + `context(ConfigManager) configSourceHost(vararg sources)`：
  - `beginInit` 依次 `push(layer, 0)` → **参数越靠后优先级越高**；同 key 同实例重复 init 幂等。
  - `onLoad` = 逐层 `load()` + `resolve()`；`onSave` = `saveDirty()`；`onForcedSave` 只保存 host 自带的层。
  - `Full` 层**不会自动补全**：load 之后由调用方 `manager.materialize(layer, missingOnly = true)`。
- `ConfigManager`：`resolve()`、`materialize(layer, missingOnly)`、`promote(node, to)`、`clearLayer(source)`、`suspend saveDirty(): Map<String, Throwable>`、`savable(key)`（以及无层兼容的 `savable()` / `markSaved()`）。
- `origin`：`Config<*>.origin` → `ValueOrigin.Default` / `ValueOrigin.From(layerKey)`；`node.inherit(from = null)` 摘除条目、`ConfigGroup.inheritAll(from)` 批量摘除。
- 写入语义（分层时）：`setValue` → `requireWritable`（writeTarget 存在、可写、已 load）→ 写 writeTarget 文档 + markDirty → `resolve`；**若被更高层遮蔽，只写层、生效值与广播都不变**。
  未挂层时保持旧的单文档行为。

## 4. IbukiGourd：多档案配置（通用化 API，回应 HS 反馈）

### 4.1 核心变化

- 原 `ClientConfigProfiles` 全局单例已删除，替换为可实例化的 `ConfigProfileScope`，按 scope 隔离，不再全局共享。
- **opt-in**：`ClientModConfigManager(modId, name, persistence = { yaml() }, profileScope: ConfigProfileScope? = null)`。
  - `profileScope == null`（默认）→ **不启用档案**：走旧的单文件 `localFileConfig`（`config/<modId>/<name>.yml`），不建 `profiles/`、不写 token、界面不显示选择器，行为同 1.1.x。
  - 传入 scope → 构造期 `configSourceHost(globalSource)`（Full 全局层）并 `scope.register(this)`。
- IG 自己 opt-in：`igConfigProfileScope = ConfigProfileScope(id = "ibukigourd", rootDir = config/ibukigourd)`；`IGConfig(..., profileScope = igConfigProfileScope)`；`IbukiGourdModScreen` 传 `profileScope = IGConfig.profileScope`。
- 一个 scope 拥有独立的 `selection` / `profileNames` / token / 根目录 / 参与者集合；HS 的 scope 与 IG 的 scope 互不影响，共享时显式把两边 manager / participant 注册进同一 scope。

### 4.2 公共 API

```kotlin
class ConfigProfileScope(
    val id: String,
    val rootDir: Path,
    val tokenFile: Path = rootDir.resolve("selected-profile.txt"),
) {
    val selection: StateFlow<ProfileSelection>          // Global | Custom(name)
    val profileNames: StateFlow<List<String>>
    val lastProfileName: String?                        // 最近生效过的自定义档案名
    val restored: Boolean
    val profilesDir: Path                               // rootDir/profiles
    fun close()                                          // 取消内部异步协程作用域
    fun onAsyncError(listener: (Throwable) -> Unit): () -> Unit   // 监听异步失败；返回退订句柄

    fun register(manager: ClientModConfigManager)       // 同一实例重复忽略；校验 profileScope 与同 modId+name；restored 后异步套用
    fun register(participant: ProfileParticipant)        // 按 id 去重；restored 后异步 activate 当前选择
    fun onSelectionChanged(listener: (from: ProfileSelection, to: ProfileSelection) -> Unit): () -> Unit
    suspend fun refresh(): Result<Unit>                  // 扫描 profilesDir 刷新 profileNames（挂起，内部 IO + 互斥锁）

    suspend fun restore(): Result<Unit>                  // 启动恢复（不调用 saveCurrent）
    suspend fun selectGlobal(): Result<Unit>
    suspend fun selectProfile(name: String): Result<Unit>   // 先刷新并校验档案目录真实存在
    suspend fun createProfile(name: String, start: ProfileStart): Result<Unit>  // 只创建，不切换；参与者 choice = null
    suspend fun createProfile(name: String, start: ProfileStart, participantChoices: Map<String, ProfileCreateChoice>): Result<Unit>
    suspend fun deleteProfile(name: String): Result<Unit>                       // 正在使用则先切回全局
    fun createOptionEntries(): List<ProfileCreateOptionEntry>   // 已登记参与者声明的非空选项组（供新建表单渲染）

    fun profileDir(name: String): Path
    fun escapeName(name: String): String
    fun unescapeName(escaped: String): String
    fun activeProfileSource(manager: ClientModConfigManager): LocalFileSource?
    fun inheritFromActiveProfile(config: Config<*>)      // 重置修饰键：从当前档案摘除，回落全局
    companion object { const val GLOBAL_KEY = "global"; const val PROFILE_KEY = "profile" }
}

interface ProfileParticipant {
    val id: String
    fun createOptions(): ProfileCreateOptionGroup? = null                                              // 声明自己的新建选项组；null/空 = 不出现在表单
    suspend fun saveCurrent(scope: ConfigProfileScope): Result<Unit>                                   // 切出前保存当前数据
    suspend fun activate(scope: ConfigProfileScope, target: ProfileSelection): Result<Unit>            // 切入后加载（Global = 该参与者的全局数据）
    suspend fun create(scope: ConfigProfileScope, profile: String, choice: ProfileCreateChoice?): Result<Unit>  // 按自己的选项初始化；null = 默认内容
    suspend fun delete(scope: ConfigProfileScope, profile: String): Result<Unit>
}

sealed interface ProfileText {
    data class Literal(val text: String) : ProfileText
    data class Translatable(val key: String, val args: List<Any> = emptyList()) : ProfileText
}
data class ProfileCreateOption(val id: String, val label: ProfileText, val needsSource: Boolean = false)
data class ProfileCreateOptionGroup(val title: ProfileText, val options: List<ProfileCreateOption>)
data class ProfileCreateOptionEntry(val participantId: String, val group: ProfileCreateOptionGroup)
data class ProfileCreateChoice(val optionId: String, val source: ProfileSelection? = null)
```

- `ProfileSelection`（`Global` / `Custom(name)`）与 `ProfileStart`（`Empty` / `CopyGlobal` / `Defaults` / `FromProfileDelta(source)` / `FromProfileMerged(source)`）不变；`ProfileStart` 只作用于配置树（`ClientModConfigManager`），参与者不再接收它。
- 参与者创建选项：`createOptions()` 返回自己的 `ProfileCreateOptionGroup`（`title` + 互斥 `options`，第一个为默认选中）；选项 `needsSource = true` 时，`ProfileCreateChoice.source` 为 `ProfileSelection`（`Global` = 该参与者的全局数据，`Custom(name)` = 已有档案中该参与者的数据）。选项语义（复制 / 空 / 其他）完全由参与者定义与解释；`choice == null` 表示未提供选择，由参与者采用默认初始内容。
- `ConfigProfileSelector(scope: ConfigProfileScope, modifier = Modifier)`；`ConfigManagerWrapper(manager, modifier = Modifier, groupListMinWidth = …, groupListMaxWidth = …, profileScope: ConfigProfileScope? = (manager as? ClientModConfigManager)?.profileScope)`（在参数末尾；默认自动取 manager 的 scope，显式传 `null` 隐藏选择器）；`ConfigUIWrapper` 默认管理器包装沿用该默认值。`profileScope == null` 的 manager 不显示选择器。
- `ResetButton`：仅当 `manager.profileScope != null` 且当前档案覆盖该项时，按住 `reset_to_global_key_code` 才变为「摘除当前档案条目回落全局」；其余保持原行为。
- 非 scope 的 manager：`ClientModConfigHandler.initManager` 不再 materialize / 不 restore token / 不设 writeTarget。

### 4.3 目录 / token

```
<scope.rootDir>/profiles/<转义档案名>/<modId>.<manager名>.yml   ← 该 manager 的档案层（Sparse）
<scope.tokenFile>                                      ← 默认 <rootDir>/selected-profile.txt：global | profile:<name>
```

- IG scope 的 rootDir = `config/ibukigourd` → 保持 `config/ibukigourd/profiles/...` 与 `config/ibukigourd/selected-profile.txt`。
- 档案文件名 = `<modId>.<manager名>`（`ClientModConfigManager.profileFileBaseName`），共享 scope 时不同 mod 的同名 manager 不再互相覆盖；同 scope 登记第二个同 modId+同名 manager 会抛 `IllegalArgumentException`。

### 4.4 切换事务（`selectGlobal` / `selectProfile`）

1. 目标校验：Custom 必须存在于 `profileNames` 且档案目录存在；与当前相同时：若有 persistToken 仍写一次 token（同选择 no-op 也会把残留 token 修正），然后成功返回。
2. **prepare / 保存当前**：每个 participant `saveCurrent(scope)` → 失败即中止；每个 manager `saveDirty()` → 有失败层即中止（不摘旧层，脏标记保留）。
3. **prepare / 预载新层**：target = Custom 时对每个 manager 新建 `LocalFileSource` 并 `load()`；目录不存在、`load` 失败或 `document == null` 即中止（不动栈、不设 writeTarget）。
4. **commit / managers**：移除旧档案层 → push 新层并设 `writeTarget`（target = Global 时 `writeTarget = globalSource`）→ `resolve()`。保存旧挂载层快照，供回滚。
5. **commit / participants**：逐个 `activate(scope, target)`（此时 manager 已是新档案的值）；任一失败 → 已激活者与**失败的参与者本身**都 best-effort 回滚为 `activate(scope, current)`，并把 manager 层栈回滚到旧挂载层快照，返回 failure（回滚错误作为 suppressed 附上）。
6. `selection` 更新；写 token（失败如实返回 failure，消息注明「选择已切换，但写入选择记录失败」）；`onSelectionChanged` 在释放互斥锁之后通知（current → target），监听器里可安全调用挂起接口；无选择的同值 no-op 仍按 persistToken 写 token。

### 4.5 新建 / 删除

- `createProfile(name, start, participantChoices = emptyMap())`：名称校验（非空；非法字符 `\ / : * ? " < > |` 与控制字符；尾随 `.`；Windows 保留名 `CON/PRN/AUX/NUL/COM1-9/LPT1-9`；大小写不敏感重名）→ 校验声明了选项的参与者的选择（选项 id 必须存在；`needsSource` 选项必须有来源；`Custom(name)` 来源必须在 `profileNames` 中）→ 非 Empty 时对每个 manager 生成起始文档并写入（来源读取或写入失败即回滚并返回 failure）→ `createDirectories(profileDir)` → 每个 participant `create(scope, profile, participantChoices[p.id])`（失败则先对失败参与者本身 `delete`、再回滚已成功的参与者并删目录，回滚错误作为 suppressed）→ `refresh()`。**不切换选择**，调用方成功后自行 `selectProfile`。`createProfile(name, start)` 重载等价于 `participantChoices = emptyMap()`（参与者收到 `choice = null`）。
- `deleteProfile(name)`：不存在 → failure；当前选中该档案 → 先 `selectGlobal()`（失败则中止删除）→ 每个 participant `delete(name)` 收集失败 → 递归删目录（失败记录）→ `refresh()`；任一失败返回带错误列表的 failure（不吞）。
- `escapeName` 保留（`%` / 非法 / 控制字符 → `%XX`）；目录名与档案名可互转。

### 4.6 并发 / 线程

- `restore` / `selectGlobal` / `selectProfile` / `createProfile` / `deleteProfile` 由 scope 内部 `Mutex` 串行化，无 `runBlocking`；文件 I/O 走 nebula 的 `withContext(Dispatchers.IO)` 与本地 `withContext(IO)`。
- `selection` / `profileNames` 为 `StateFlow`（线程安全）；Compose UI 用 `collectAsState()` 订阅并经 `rememberCoroutineScope().launch` 调挂起接口。
- `register` 的晚注册套用由内部 `CoroutineScope(SupervisorJob() + Dispatchers.IO)` 异步执行；错误进日志与 `onAsyncError`（错误回调在互斥锁外触发）。登记一个尚未 `init()` 的 manager 时记录告警，套用延迟到其 `init()` 后再次登记时执行。
- `close()` 置 `closed = true` 并取消内部异步作用域；closed 后不再调度晚注册套用。
- 建议：涉及配置树观察者 / UI 的调用放主线程协程；纯脚本 / 批处理可在 IO 线程调用。

### 4.7 配置界面

- 左列底部选择器只在 `ConfigManagerWrapper(profileScope != null)` 时渲染：`全局 | 自定义` 横向等宽分段 → 选中自定义后 `AnimatedVisibility` 展开 `SelectorTrigger`（显示档案名）→ 打开 `ProfileSelectDialog`（`SelectorItem` 单选列表 + 同行 `RemoveConfirmButton` + 右下角浮动新建按钮 + 新建表单 + 错误文本展示）。
- 新建表单：「起始来源」横向分段单选；子选项 `AnimatedContent`；「其他档案」来源为只读选择器 dialog（不能新建 / 删除）；底部右侧「取消 / 新建」；创建成功后 `createProfile` → `selectProfile`，不关闭上级 dialog，回列表高亮新档案。
- 新建表单的参与者区：`scope.createOptionEntries()` 按登记顺序为每个声明了选项的参与者渲染「组标题 + 横向分段单选（第一个默认选中）」，选中项 `needsSource = true` 时再渲染来源 `SelectorTrigger`（点开只读 `ProfileSourcePickDialog`：`全局` + 已有档案名）；未声明选项的参与者不出现。提交时组装 `Map<participantId, ProfileCreateChoice>` 传入 `createProfile`。表单整体可滚动（`heightIn(max = 420.dp)`）。
- 所有操作结果用 `Result` 的异常消息展示，失败不清空已填状态。

### 4.8 验收修复记录（HS 两轮反馈）

- 未启用档案（`profileScope == null`）不读取修饰键分派：按住 Shift 不再影响其重置按钮（保持 `!isDefault` 原逻辑）。
- 共享 scope 的档案文件名改为 `<modId>.<name>.yml`；同 scope 登记重复 modId+同名 manager fail-fast；`register(manager)` 校验 `manager.profileScope === this`。
- manager 在 `init()` 完成（global 层已入栈）后向 scope 登记；scope 已 restored 时异步套用当前选择。未 `init()` 的 manager 登记时告警并延迟到 `init()` 后套用。
- `restore()` 在 `stateLock` 内同时置 `restored = true` 并捕获晚注册名单，之后 `register()` 自行异步套用，晚注册参与者不会双调 `activate`。
- `refresh()` 为挂起 + Dispatchers.IO + 互斥锁；`selectProfile` 先刷新并校验档案目录真实存在；`loadProfileSource` 也校验目录存在，缺失文件不会被当成空档案。
- 切换失败时**失败的参与者本身**也会收到 best-effort `activate(current)`；`createProfile` 失败时失败的参与者本身收到 `delete(profile)`；回滚错误记为 suppressed。
- `onSelectionChanged` / `onAsyncError` 返回退订句柄，错误监听支持多个；回调都在互斥锁之外触发（监听器里可调用挂起接口）。`close()` 置 `closed = true` 并取消内部异步作用域。
- 不再有静态 scope 注册表：随客户端启动自动 `restore()` 的范围 = `ClientModConfigHandler.registerScope(scope)` 显式登记的作用域 + 已登记 manager 的 `profileScope`。仅含 participant 的作用域需显式 `registerScope`。
- `ConfigManagerWrapper` 的 `profileScope` 参数移到末尾（不破坏旧的位置传参），默认值取 `(manager as? ClientModConfigManager)?.profileScope`；显式传 `null` 可隐藏选择器。
- `ConfigProfileSelector`：新建成功后若 `selectProfile` 失败，会回到档案列表并高亮新档案，同时显示错误文本（不会停留在新建表单重复报同名）。

## 5. 其他改动 / 注意

- `ClientModConfigManager` 构造签名：`(modId, name, persistence = { yaml() }, profileScope = null)`。`profileScope == null` 时走 `localFileConfig`；enabled 时有 `open val globalDir` / `globalSource` / `profileFileBaseName` / `profileSource(profileDir: Path)` / `suspend writeProfileDocument(profileDir: Path, doc)`；`init()` 末尾向 scope 登记（构造期不登记）。
- `ModConfigManager` 没有 `configPath`；`persistence` 为 protected 属性。
- `ServerModConfigManager`：`init(server)` 只在首次装存储 + `init()`，之后仅更新 server；服务端未接入档案模型（仍单文件）。`ServerModConfigHandler.initManager` 空遍历 bug 已修。
- `ConfigKeybind` / `ConfigToggleKeybind` / `ConfigVector` 公开 API 不变。`IGConfig.Gui.resetToGlobalKeyCode` 新配置项。

## 6. 已知限制

- 选中的 scope 单值全局状态（每个 scope 一个 selection），不按存档 / 服务器自动切换。
- 档案的「增量 / 全量」仅由文档内容决定；全量档案不随全局变化，可用重置修饰键逐项摘除回全局。
- 档案层仅覆盖 `ClientModConfigManager`；非配置树数据由 `ProfileParticipant` 接入。
- 共享同一 scope 的多个 manager 档案文件按 `<modId>.<manager名>.yml` 命名，不再冲突；同 scope 同 modId+同名 manager 登记即 fail-fast。
- `refresh()` 为挂起接口（Dispatchers.IO + 互斥锁），`selectProfile` 只接受磁盘上真实存在的档案目录。
- 旧 13:14 本地快照的档案文件名是 `<manager名>.yml`，现在读取 `<modId>.<manager名>.yml`，不自动读取或迁移旧文件；本地若留有旧档案，把文件重命名为 `<modId>.<manager名>.yml` 即可（旧快照未对外发布）。

## 7. 验证记录

- IDEA MCP `build_project`（全项目）：`isSuccess: true`，`problems: []`。
- 单测（IDEA run configuration `ConfigProfileScopeTest`，退出码 0）：JUnit XML `common/build/test-results/test/TEST-moe.forpleuvoir.ibukigourd.config.profile.ConfigProfileScopeTest.xml` → `tests="12" skipped="0" failures="0" errors="0"`（2026-12-16 18:34:54 +08:00；含参与者创建选项与无选项参与者两个新用例）。
- `AseParserTest`（预存问题，与本轮无关）：IDEA run configuration 退出码 1，XML `tests="4" failures="3"`，失败均为 `fixture not found: fixtures/tab.aseprite`（仓库 `common/src/test/resources/fixtures` 只有 4 个 button 资源，缺 `tab.aseprite` / `drop_menu.aseprite`）。
- 本地 Maven 已重新发布（IDEA run configuration `publishModToLocalRepository`，`BUILD SUCCESSFUL`，2026-12-16 18:35:27 +08:00）：common / fabric / neoforge 三个 1.2.0 jar 均含 `ConfigProfileScope*`、`ProfileCreateOption` / `ProfileCreateOptionGroup` / `ProfileCreateOptionEntry` / `ProfileCreateChoice` / `ProfileText` 等新类型，`ConfigProfileSelectorKt` 引用 `createOptionEntries`，语言资源含 `profile.source_title` 与 `misc.reset_to_global`。