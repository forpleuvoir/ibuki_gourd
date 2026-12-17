package moe.forpleuvoir.ibukigourd.config.profile

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import moe.forpleuvoir.ibukigourd.config.ClientModConfigManager
import moe.forpleuvoir.ibukigourd.util.logger
import moe.forpleuvoir.nebula.config.Config
import moe.forpleuvoir.nebula.config.flat
import moe.forpleuvoir.nebula.config.inherit
import moe.forpleuvoir.nebula.config.path
import moe.forpleuvoir.nebula.config.source.LocalFileSource
import moe.forpleuvoir.nebula.config.util.getPath
import moe.forpleuvoir.nebula.config.util.putPath
import moe.forpleuvoir.nebula.serialization.base.SerializeElement
import moe.forpleuvoir.nebula.serialization.base.SerializeObject
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.IdentityHashMap
import java.util.Locale

/** 当前生效的配置：全局，或某个自定义档案。 */
sealed interface ProfileSelection {
    data object Global : ProfileSelection
    data class Custom(val name: String) : ProfileSelection
}

/** 新建自定义档案时的起始来源。 */
sealed interface ProfileStart {
    /** 空档案：不写任何条目，全部继承全局。 */
    data object Empty : ProfileStart
    /** 全量复制全局配置。 */
    data object CopyGlobal : ProfileStart
    /** 全部写入默认值。 */
    data object Defaults : ProfileStart
    /** 复制某档案已有的条目（增量）。 */
    data class FromProfileDelta(val source: String) : ProfileStart
    /** 复制某档案合并全局后的全部生效值（全量）。 */
    data class FromProfileMerged(val source: String) : ProfileStart
}

/** 创建选项 / 选项组里的显示文案：字面文本或翻译键（+参数）。 */
sealed interface ProfileText {
    /** 字面文本。 */
    data class Literal(val text: String) : ProfileText

    /** 翻译键与可选参数，由 UI 按当前语言渲染。 */
    data class Translatable(val key: String, val args: List<Any> = emptyList()) : ProfileText
}

/**
 * 新建档案时某参与者的一个初始内容选项；语义（复制 / 空 / 其他）由参与者自己解释。
 *
 * @property id 选项标识（同一参与者内唯一），原样回传到 [ProfileCreateChoice.optionId]
 * @property label 选项显示文案
 * @property needsSource 选中该选项时是否还需要选择来源：`Global` = 该参与者的全局数据，`Custom(name)` = 某已有档案中该参与者的数据
 */
data class ProfileCreateOption(
    val id: String,
    val label: ProfileText,
    val needsSource: Boolean = false,
)

/**
 * 参与者声明的新建档案选项组：一组互斥选项，第一个为表单默认选中。
 *
 * @property title 新建表单中该组的标题
 * @property options 互斥选项（非空）
 */
data class ProfileCreateOptionGroup(
    val title: ProfileText,
    val options: List<ProfileCreateOption>,
)

/** 新建表单的渲染条目：参与者 id 与它声明的 [ProfileCreateOptionGroup]。 */
data class ProfileCreateOptionEntry(
    val participantId: String,
    val group: ProfileCreateOptionGroup,
)

/**
 * 新建档案时传给 [ProfileParticipant.create] 的选择结果。
 *
 * @property optionId 选中的 [ProfileCreateOption.id]
 * @property source 选中来源（仅 `needsSource = true` 的选项有值）
 */
data class ProfileCreateChoice(
    val optionId: String,
    val source: ProfileSelection? = null,
)

/**
 * 非配置树数据的档案参与者：与 [ClientModConfigManager] 一起加入同一个 [ConfigProfileScope]，
 * 随选择切换同步保存 / 加载 / 新建 / 删除自己的数据。
 *
 * 数据模型由参与者自己定义（可以是每档案一份独立快照，不必是「全局 + 档案覆盖层」的层栈）；scope 只负责在
 * 切换 / 新建 / 删除时调用对应方法。
 *
 * 契约：
 * - [ProfileSelection.Global] 表示该参与者的全局数据，[ProfileSelection.Custom] 表示某档案的数据。
 * - [createOptions] 声明新建档案时的选项组；新建表单按它渲染，选定结果经 [ProfileCreateChoice] 传给 [create]。
 *   选项语义（复制 / 空 / 其他）完全由参与者解释；`choice == null` 表示调用方未提供选择，参与者应采用自己的默认初始内容。
 * - 各方法都收到所属 scope，可用 [ConfigProfileScope.profileDir] 取得该档案的目录。
 * - 回调里抛出的异常或返回的失败都会中止操作并触发回滚（失败的参与者本身也会再收到一次 best-effort 的 `activate(current)` / `delete(profile)`）。
 */
interface ProfileParticipant {
    /** 参与者标识（同一作用域内唯一）。 */
    val id: String

    /**
     * 新建档案时该参与者的选项组；返回 null 或空 `options` 表示不在新建表单中出现（[create] 收到 `choice == null`）。
     * 应在表单渲染时可快速返回，不应做耗时 IO。
     */
    fun createOptions(): ProfileCreateOptionGroup? = null

    /** 切出当前档案前保存当前数据。 */
    suspend fun saveCurrent(scope: ConfigProfileScope): Result<Unit>

    /** 切入目标后加载对应数据；[ProfileSelection.Global] 表示该参与者的全局数据。 */
    suspend fun activate(scope: ConfigProfileScope, target: ProfileSelection): Result<Unit>

    /**
     * 按 [choice] 初始化新档案的参与者数据；[choice] 为 null 表示未提供选择，参与者采用自己的默认初始内容。
     * 失败时 scope 会回滚已写入内容（并再次调用本参与者的 [delete]）。
     */
    suspend fun create(scope: ConfigProfileScope, profile: String, choice: ProfileCreateChoice?): Result<Unit>

    /** 删除档案对应的数据。 */
    suspend fun delete(scope: ConfigProfileScope, profile: String): Result<Unit>
}

/** 捕获异常但放行协程取消。 */
private suspend inline fun <T> catching(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    Result.failure(e)
}

/**
 * 配置档案作用域：一个 scope 拥有独立的档案名集合、当前选择、token 文件、档案根目录与参与者。
 *
 * 面向 IG 的 [ClientModConfigManager]（启用档案时由其 `profileScope` 参数登记）：配置树参与者是这些 manager，
 * 其它数据由 [ProfileParticipant] 接入。只接受 [ClientModConfigManager]（其全局层与档案层由 IG 管理）；
 * 任意 nebula `ConfigManager` 可直接用 nebula 的分层 API 自行搭建。
 *
 * 目录约定：`[rootDir]/profiles/[转义档案名]/[modId].[manager名].yml` 与 `[tokenFile]`（默认 `[rootDir]/selected-profile.txt`）。
 * 切换 / 新建 / 删除 / restore / refresh 均为挂起接口，内部用互斥锁串行化，可在任意线程调用，结果以 [Result] 返回。
 * 客户端启动自动 restore 的范围：通过 `ClientModConfigHandler.registerScope(scope)` 显式登记的作用域，以及已登记 manager 的 `profileScope`。
 * `onSelectionChanged` / `onAsyncError` 的回调都在互斥锁之外触发。
 *
 * @param id 作用域标识（日志用）
 * @param rootDir 作用域根目录（档案根 `profiles/` 与默认 token 都在它下面）
 * @param tokenFile 上次选择的持久化文件，内容 `global` 或 `profile:[name]`
 */
class ConfigProfileScope(
    val id: String,
    val rootDir: Path,
    val tokenFile: Path = rootDir.resolve("selected-profile.txt"),
) {

    private val log = logger()

    private val mutex = Mutex()

    private val asyncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 保护 [managers] / [participants] / [restored] / [listeners] / [errorListeners] 的登记与快照。 */
    private val stateLock = Any()

    private val managers = mutableListOf<ClientModConfigManager>()

    private val participants = mutableListOf<ProfileParticipant>()

    private val listeners = mutableListOf<(ProfileSelection, ProfileSelection) -> Unit>()

    private val errorListeners = mutableListOf<(Throwable) -> Unit>()

    private val mounted = IdentityHashMap<ClientModConfigManager, LocalFileSource>()

    private val _selection = MutableStateFlow<ProfileSelection>(ProfileSelection.Global)

    /** 当前选择。 */
    val selection: StateFlow<ProfileSelection> = _selection.asStateFlow()

    private val _profileNames = MutableStateFlow<List<String>>(emptyList())

    /** 已有自定义档案名（升序）。 */
    val profileNames: StateFlow<List<String>> = _profileNames.asStateFlow()

    /** 最近一次生效过的自定义档案名。 */
    @Volatile
    var lastProfileName: String? = null
        private set

    /** [restore] 是否已执行过。 */
    @Volatile
    var restored: Boolean = false
        private set

    /** 档案根目录：`[rootDir]/profiles`。 */
    val profilesDir: Path get() = rootDir.resolve("profiles")

    /** 是否已 [close]；关闭后不再接受晚注册的异步套用调度。 */
    @Volatile
    var closed: Boolean = false
        private set

    /** 标记关闭并取消内部异步作用域（晚注册套用等）；已登记的选择 / 参与者状态保留。 */
    fun close() {
        closed = true
        asyncScope.cancel()
    }

    // ---------------------------------------------------------------- 注册

    /**
     * 登记一个配置管理器作为参与者；同一实例重复登记忽略。
     *
     * @throws IllegalArgumentException 该 manager 的 [ClientModConfigManager.profileScope] 不是本 scope，
     * 或本 scope 已登记同 modId + 同名 的另一 manager
     */
    fun register(manager: ClientModConfigManager) {
        var schedule: Boolean
        synchronized(stateLock) {
            if (managers.none { it === manager }) {
                require(manager.profileScope === this) {
                    "manager[${manager.modId}/${manager.name}] uses a different profileScope than scope[$id]"
                }
                require(managers.none { it.modId == manager.modId && it.name == manager.name }) {
                    "scope[$id] already contains a manager with the same name: ${manager.modId}/${manager.name}"
                }
                managers += manager
            }
            schedule = restored && !closed
        }
        if (schedule) scheduleManagerApply(manager)
    }

    /** 登记一个非配置树的数据参与者；同一 [ProfileParticipant.id] 重复登记忽略。 */
    fun register(participant: ProfileParticipant) {
        var schedule: Boolean
        synchronized(stateLock) {
            if (participants.none { it.id == participant.id }) participants += participant
            schedule = restored && !closed
        }
        if (schedule) scheduleParticipantActivate(participant)
    }

    /** 监听选择切换（切出 → 切入）；回调在切换协程里同步调用。返回退订句柄。 */
    fun onSelectionChanged(listener: (from: ProfileSelection, to: ProfileSelection) -> Unit): () -> Unit {
        synchronized(stateLock) { listeners += listener }
        return { synchronized(stateLock) { listeners -= listener } }
    }

    /** 监听内部异步操作（晚注册套用等）的失败；返回退订句柄。 */
    fun onAsyncError(listener: (Throwable) -> Unit): () -> Unit {
        synchronized(stateLock) { errorListeners += listener }
        return { synchronized(stateLock) { errorListeners -= listener } }
    }

    private fun managersSnapshot(): List<ClientModConfigManager> = synchronized(stateLock) { managers.toList() }

    private fun participantsSnapshot(): List<ProfileParticipant> = synchronized(stateLock) { participants.toList() }

    /** 已登记参与者的非空新建选项组（按登记顺序），供新建表单渲染。未声明选项的参与者不出现。 */
    fun createOptionEntries(): List<ProfileCreateOptionEntry> =
        participantsSnapshot().mapNotNull { p ->
            val group = runCatching { p.createOptions() }.getOrNull() ?: return@mapNotNull null
            if (group.options.isEmpty()) null else ProfileCreateOptionEntry(p.id, group)
        }

    // ---------------------------------------------------------------- 目录 / 名称

    /** 某档案的目录：`[profilesDir]/[转义名]`。 */
    fun profileDir(name: String): Path = profilesDir.resolve(escapeName(name))

    /** 档案名转义为目录名：非法字符与 `%` 按 UTF-8 字节编码为 `%XX`。 */
    fun escapeName(name: String): String {
        val sb = StringBuilder()
        for (ch in name) {
            if (ch == '%' || ch in ILLEGAL_CHARS || ch.code < 0x20) {
                for (b in ch.toString().toByteArray(StandardCharsets.UTF_8)) {
                    sb.append('%').append("%02X".format(b.toInt() and 0xFF))
                }
            } else sb.append(ch)
        }
        return sb.toString()
    }

    /** 目录名还原为档案名。 */
    fun unescapeName(escaped: String): String {
        if ('%' !in escaped) return escaped
        val bytes = ByteArrayOutputStream()
        var i = 0
        while (i < escaped.length) {
            val c = escaped[i]
            if (c == '%' && i + 2 < escaped.length) {
                val v = escaped.substring(i + 1, i + 3).toIntOrNull(16)
                if (v != null) {
                    bytes.write(v)
                    i += 3
                    continue
                }
            }
            val bs = c.toString().toByteArray(StandardCharsets.UTF_8)
            bytes.write(bs, 0, bs.size)
            i++
        }
        return bytes.toString(StandardCharsets.UTF_8)
    }

    private suspend fun refreshLocked() {
        val dir = profilesDir
        val names = LinkedHashSet<String>()
        catching {
            withContext(Dispatchers.IO) {
                if (Files.isDirectory(dir)) {
                    Files.list(dir).use { stream ->
                        stream.forEach { p -> if (Files.isDirectory(p)) names += unescapeName(p.fileName.toString()) }
                    }
                }
            }
        }.onFailure { log.error("[$id] Failed to scan profile directory: $dir", it) }
        _profileNames.value = names.sorted()
    }

    /** 重新扫描档案根目录，刷新 [profileNames]（挂起，内部走 IO；在互斥锁内执行）。 */
    suspend fun refresh(): Result<Unit> = mutex.withLock {
        refreshLocked()
        Result.success(Unit)
    }

    // ---------------------------------------------------------------- 选择状态

    /** 一次切换的结果：对外的 Result + 需要通知的选择变化（选择变化在互斥锁外通知，避免监听器回入 scope 死锁）。 */
    private class TransitionOutcome(
        val result: Result<Unit>,
        val changed: Pair<ProfileSelection, ProfileSelection>? = null,
    )

    private suspend fun transition(block: suspend () -> TransitionOutcome): Result<Unit> {
        val outcome = mutex.withLock { block() }
        outcome.changed?.let { notifySelectionChanged(it.first, it.second) }
        return outcome.result
    }

    /** 启动恢复：读 token 并按它初始化各参与者；不调用 saveCurrent。 */
    suspend fun restore(): Result<Unit> {
        var outcome: TransitionOutcome? = null
        val lateErrors = mutableListOf<Throwable>()
        val result = mutex.withLock {
            if (restored) return@withLock Result.success(Unit)
            refreshLocked()
            val parsed = readToken()?.let(::parseToken)
            val names = _profileNames.value
            val target = when {
                parsed is ProfileSelection.Custom && parsed.name !in names -> ProfileSelection.Global
                parsed != null -> parsed
                else -> ProfileSelection.Global
            }
            val managersBefore = managersSnapshot()
            val participantsBefore = participantsSnapshot()
            val o = applySelection(target, initial = true, persistToken = parsed != target)
            outcome = o
            // 与 restored = true 在同一把锁下捕获晚注册名单：之后 register() 会自行异步套用，避免双调
            val lateManagers: List<ClientModConfigManager>
            val lateParticipants: List<ProfileParticipant>
            synchronized(stateLock) {
                restored = true
                lateManagers = managers.filter { m -> managersBefore.none { it === m } }
                lateParticipants = participants.filter { p -> participantsBefore.none { it.id == p.id } }
            }
            val latest = _selection.value
            for (m in lateManagers) {
                applyToManagerLocked(m)?.let { lateErrors += it }
            }
            for (p in lateParticipants) {
                catching { p.activate(this, latest) }.getOrElse { Result.failure(it) }.onFailure {
                    lateErrors += IllegalStateException("Failed to load profile data for participant '${p.id}'", it)
                }
            }
            o.result
        }
        outcome?.changed?.let { notifySelectionChanged(it.first, it.second) }
        lateErrors.forEach { reportAsyncError(it) }
        return result
    }

    /** 切到全局。 */
    suspend fun selectGlobal(): Result<Unit> = transition {
        applySelection(ProfileSelection.Global, initial = false, persistToken = true)
    }

    /** 切到某自定义档案（先刷新并确认档案目录真实存在）。 */
    suspend fun selectProfile(name: String): Result<Unit> = transition {
        refreshLocked()
        val exists = withContext(Dispatchers.IO) { Files.isDirectory(profileDir(name)) }
        if (name !in _profileNames.value || !exists) {
            TransitionOutcome(Result.failure(IllegalArgumentException("Profile does not exist: $name")))
        } else {
            applySelection(ProfileSelection.Custom(name), initial = false, persistToken = true)
        }
    }

    /**
     * 切换选择：prepare（保存当前 + 预载新层）→ commit（先提交 manager 层栈，再激活参与者）→ 失败回滚。
     * 任一步失败返回错误并保持切换前状态。返回的 [TransitionOutcome.changed] 由调用方在互斥锁外通知。
     */
    private suspend fun applySelection(target: ProfileSelection, initial: Boolean, persistToken: Boolean): TransitionOutcome {
        val current = _selection.value
        if (!initial && target == current) {
            val tokenError = if (persistToken) writeToken(tokenOf(target)).exceptionOrNull() else null
            return if (tokenError != null) {
                TransitionOutcome(Result.failure(IllegalStateException("Failed to write selection record: $tokenFile", tokenError)))
            } else TransitionOutcome(Result.success(Unit))
        }

        val managersSnapshot = managersSnapshot()
        val participantsSnapshot = participantsSnapshot()

        // ---- prepare 1：保存当前状态
        if (!initial) {
            for (p in participantsSnapshot) {
                val r = catching { p.saveCurrent(this) }.getOrElse { Result.failure(it) }
                if (r.isFailure) {
                    return TransitionOutcome(Result.failure(IllegalStateException("Failed to save profile data for participant '${p.id}'", r.exceptionOrNull())))
                }
            }
            for (m in managersSnapshot) {
                if (m.sources[GLOBAL_KEY] == null) continue
                val failures = catching { m.saveDirty() }.getOrElse { mapOf("save" to it) }
                if (failures.isNotEmpty()) {
                    val first = failures.entries.first()
                    return TransitionOutcome(
                        Result.failure(IllegalStateException("Failed to save configuration layer [${m.modId}/${m.name}:${first.key}]", first.value))
                    )
                }
            }
        }

        // ---- prepare 2：预载新档案层（全部 load 成功才动栈）
        val prepared = IdentityHashMap<ClientModConfigManager, LocalFileSource>()
        if (target is ProfileSelection.Custom) {
            for (m in managersSnapshot) {
                if (m.sources[GLOBAL_KEY] == null) continue
                val r = loadProfileSource(m, target.name)
                if (r.isFailure) {
                    return TransitionOutcome(Result.failure(r.exceptionOrNull() ?: IllegalStateException("Failed to load profile '${target.name}'")))
                }
                prepared[m] = r.getOrThrow()
            }
        }

        // 旧挂载层快照，供回滚使用
        val previousMounted = IdentityHashMap<ClientModConfigManager, LocalFileSource>()
        synchronized(stateLock) { previousMounted.putAll(mounted) }

        // ---- commit 1：提交 manager 层栈（成功后参与者 activate 能看到新档案的值）
        try {
            for (m in managersSnapshot) commitManager(m, target, prepared[m])
        } catch (e: Throwable) {
            val rollbackErrors = mutableListOf<Throwable>()
            rollbackManagers(managersSnapshot, current, previousMounted, rollbackErrors)
            val failure = IllegalStateException("Failed to switch configuration profile", e)
            rollbackErrors.forEach { failure.addSuppressed(it) }
            return TransitionOutcome(Result.failure(failure))
        }

        // ---- commit 2：激活非配置参与者；失败则回滚（含失败者本身）与 manager 层栈
        val activated = mutableListOf<ProfileParticipant>()
        var failedParticipant: ProfileParticipant? = null
        var failure: Throwable? = null
        for (p in participantsSnapshot) {
            val r = catching { p.activate(this, target) }.getOrElse { Result.failure(it) }
            if (r.isFailure) {
                failedParticipant = p
                failure = IllegalStateException("Failed to load profile data for participant '${p.id}'", r.exceptionOrNull())
                break
            }
            activated += p
        }
        if (failure != null) {
            val rollbackErrors = mutableListOf<Throwable>()
            for (q in activated.asReversed()) {
                catching { q.activate(this, current) }.getOrElse { Result.failure(it) }.onFailure { rollbackErrors += it }
            }
            // 失败者本身可能已部分改动数据：同样做 best-effort 回滚
            failedParticipant?.let { p ->
                catching { p.activate(this, current) }.getOrElse { Result.failure(it) }.onFailure { rollbackErrors += it }
            }
            rollbackManagers(managersSnapshot, current, previousMounted, rollbackErrors)
            rollbackErrors.forEach { failure.addSuppressed(it) }
            return TransitionOutcome(Result.failure(failure))
        }

        _selection.value = target
        if (target is ProfileSelection.Custom) lastProfileName = target.name

        val tokenFailure = if (persistToken) writeToken(tokenOf(target)).exceptionOrNull() else null
        val changed = if (current != target) current to target else null

        return if (tokenFailure != null) {
            TransitionOutcome(IllegalStateException("Profile selection changed, but writing the selection record failed: $tokenFile", tokenFailure).let { Result.failure(it) }, changed)
        } else TransitionOutcome(Result.success(Unit), changed)
    }

    private fun rollbackManagers(
        managersSnapshot: List<ClientModConfigManager>,
        current: ProfileSelection,
        previousMounted: IdentityHashMap<ClientModConfigManager, LocalFileSource>,
        errors: MutableList<Throwable>,
    ) {
        for (m in managersSnapshot) {
            val old = previousMounted[m]
            runCatching { commitManager(m, current, old) }.onFailure { errors += it }
        }
    }

    private fun commitManager(manager: ClientModConfigManager, target: ProfileSelection, source: LocalFileSource?) {
        if (manager.sources[GLOBAL_KEY] == null) return
        manager.sources.remove(PROFILE_KEY)
        if (target is ProfileSelection.Custom && source != null) {
            manager.sources.push(source, 0)
            manager.sources.writeTarget = source
            synchronized(stateLock) { mounted[manager] = source }
        } else {
            manager.sources.writeTarget = manager.sources[GLOBAL_KEY]
            synchronized(stateLock) { mounted.remove(manager) }
        }
        manager.resolve()
    }

    private suspend fun loadProfileSource(manager: ClientModConfigManager, name: String): Result<LocalFileSource> {
        val dir = profileDir(name)
        val exists = withContext(Dispatchers.IO) { Files.isDirectory(dir) }
        if (!exists) return Result.failure(IllegalStateException("Profile directory does not exist: $dir"))
        val source = manager.profileSource(dir)
        val loaded = catching { source.load() }.getOrElse { Result.failure(it) }
        loaded.onFailure {
            return Result.failure(IllegalStateException("Failed to load configuration for profile '$name' [${manager.modId}/${manager.name}]", it))
        }
        if (source.document == null) {
            return Result.failure(IllegalStateException("Failed to load configuration document for profile '$name' [${manager.modId}/${manager.name}]"))
        }
        return Result.success(source)
    }

    // ---------------------------------------------------------------- 新建 / 删除

    /**
     * 新建自定义档案（不切换选择）；配置树用 [start] 决定起始内容，参与者未提供选择（收到 `choice == null`）。
     * 名称非法 / 重名 / 任一步失败时返回错误并回滚（含失败参与者本身）。
     */
    suspend fun createProfile(name: String, start: ProfileStart): Result<Unit> =
        createProfile(name, start, emptyMap())

    /**
     * 新建自定义档案（不切换选择）。
     *
     * @param start 配置树的起始来源（[ProfileStart.Empty] 表示配置树不写条目、全部继承全局）
     * @param participantChoices 按参与者 id 给出的创建选择；未给出的参与者 [ProfileParticipant.create] 收到 null
     */
    suspend fun createProfile(
        name: String,
        start: ProfileStart,
        participantChoices: Map<String, ProfileCreateChoice>,
    ): Result<Unit> = mutex.withLock {
        refreshLocked()
        val trimmed = name.trim()
        validateNewName(trimmed, _profileNames.value).exceptionOrNull()?.let { return Result.failure(it) }

        val managersSnapshot = managersSnapshot()
        val participantsSnapshot = participantsSnapshot()

        // 校验各参与者给出的选择（声明了选项的参与者才校验选项 id / 来源）
        for (p in participantsSnapshot) {
            val choice = participantChoices[p.id] ?: continue
            val group = catching { p.createOptions() }.getOrElse {
                return Result.failure(IllegalStateException("Failed to read creation options for participant '${p.id}'", it))
            } ?: continue
            if (group.options.isEmpty()) continue
            val option = group.options.firstOrNull { it.id == choice.optionId }
                ?: return Result.failure(IllegalArgumentException("No creation option '${choice.optionId}' is available for participant '${p.id}'"))
            if (option.needsSource) {
                val source = choice.source
                ?: return Result.failure(IllegalArgumentException("Option '${option.id}' for participant '${p.id}' requires a source profile"))
                if (source is ProfileSelection.Custom && source.name !in _profileNames.value) {
                    return Result.failure(IllegalArgumentException("Source profile does not exist: ${source.name}"))
                }
            }
        }

        val dir = profileDir(trimmed)
        val createdParticipants = mutableListOf<ProfileParticipant>()
        val rollbackErrors = mutableListOf<Throwable>()

        suspend fun rollback(failedParticipant: ProfileParticipant? = null) {
            failedParticipant?.let { p ->
                catching { p.delete(this, trimmed) }.onFailure { rollbackErrors += it }
            }
            for (p in createdParticipants.asReversed()) {
                catching { p.delete(this, trimmed) }.onFailure { rollbackErrors += it }
            }
            catching { withContext(Dispatchers.IO) { dir.toFile().deleteRecursively() } }.onFailure { rollbackErrors += it }
        }

        suspend fun fail(message: String, cause: Throwable?, failedParticipant: ProfileParticipant? = null): Result<Unit> {
            rollback(failedParticipant)
            val failure = IllegalStateException(message, cause)
            rollbackErrors.forEach { failure.addSuppressed(it) }
            return Result.failure(failure)
        }

        // 1) 配置树文档
        if (start != ProfileStart.Empty) {
            for (m in managersSnapshot) {
                val doc = catching { buildDocument(m, start) }.getOrElse {
                    return fail("Failed to build initial profile contents [${m.modId}/${m.name}]", it)
                }
                catching { m.writeProfileDocument(dir, doc) }.onFailure {
                    return fail("Failed to write profile configuration [${m.modId}/${m.name}]", it)
                }
            }
        }
        catching { withContext(Dispatchers.IO) { Files.createDirectories(dir) } }.onFailure {
            return fail("Failed to create profile directory: $dir", it)
        }

        // 2) 其他参与者：各自按传入的选择初始化
        for (p in participantsSnapshot) {
            val r = catching { p.create(this, trimmed, participantChoices[p.id]) }.getOrElse { Result.failure(it) }
            if (r.isFailure) return fail("Failed to create profile data for participant '${p.id}'", r.exceptionOrNull(), p)
            createdParticipants += p
        }

        refreshLocked()
        if (trimmed !in _profileNames.value) {
            return fail("Profile was not listed after creation: $trimmed", null)
        }
        Result.success(Unit)
    }

    /** 删除自定义档案；若正在使用则先切回全局（切换失败则中止删除），删除失败如实返回错误。 */
    suspend fun deleteProfile(name: String): Result<Unit> {
        var switched: Pair<ProfileSelection, ProfileSelection>? = null
        val result = mutex.withLock {
            refreshLocked()
            if (name !in _profileNames.value) {
                return@withLock Result.failure(IllegalArgumentException("Profile does not exist: $name"))
            }

            if (_selection.value == ProfileSelection.Custom(name)) {
                val outcome = applySelection(ProfileSelection.Global, initial = false, persistToken = true)
                if (outcome.result.isFailure) return@withLock outcome.result
                switched = outcome.changed
            }

            val errors = mutableListOf<Pair<String, Throwable>>()
            for (p in participantsSnapshot()) {
                val r = catching { p.delete(this, name) }.getOrElse { Result.failure(it) }
                if (r.isFailure) errors += p.id to (r.exceptionOrNull() ?: IllegalStateException("delete failed"))
            }
            val dir = profileDir(name)
            catching {
                withContext(Dispatchers.IO) {
                    if (Files.exists(dir)) {
                        val deleted = dir.toFile().deleteRecursively()
                        if (!deleted && Files.exists(dir)) error("Failed to delete directory: $dir")
                    }
                }
            }.onFailure { errors += "profiles" to it }
            refreshLocked()
            if (errors.isNotEmpty()) {
                Result.failure(IllegalStateException("Failed to delete profile: ${errors.joinToString { it.first }}", errors.first().second))
            } else Result.success(Unit)
        }
        switched?.let { notifySelectionChanged(it.first, it.second) }
        return result
    }

    private fun validateNewName(name: String, existing: List<String>): Result<Unit> {
        if (name.isEmpty()) return Result.failure(IllegalArgumentException("Profile name must not be empty"))
        if (name.any { it in ILLEGAL_CHARS || it.code < 0x20 }) {
            return Result.failure(IllegalArgumentException("Profile name must not contain \\ / : * ? \" < > | or control characters"))
        }
        if (name.endsWith('.')) return Result.failure(IllegalArgumentException("Profile name must not end with '.'"))
        val base = name.substringBefore('.').trim().uppercase(Locale.ROOT)
        if (base in RESERVED_NAMES) return Result.failure(IllegalArgumentException("Profile name is a reserved Windows name: $name"))
        val lower = name.lowercase(Locale.ROOT)
        if (existing.any { it.lowercase(Locale.ROOT) == lower }) {
            return Result.failure(IllegalArgumentException("A profile with the same name already exists: $name"))
        }
        return Result.success(Unit)
    }

    private suspend fun buildDocument(manager: ClientModConfigManager, start: ProfileStart): SerializeObject = when (start) {
        ProfileStart.Empty -> SerializeObject()
        ProfileStart.CopyGlobal -> manager.globalSource.document?.deepCopy() ?: SerializeObject()
        ProfileStart.Defaults -> SerializeObject().also { doc ->
            for (node in manager.leafConfigs()) doc.putPath(node.path, node.defaultElement())
        }
        is ProfileStart.FromProfileDelta -> readProfileDocument(manager, start.source).deepCopy()
        is ProfileStart.FromProfileMerged -> SerializeObject().also { doc ->
            val src = readProfileDocument(manager, start.source)
            val glob = manager.globalSource.document
            for (node in manager.leafConfigs()) {
                val element = src.getPath(node.path) ?: glob?.getPath(node.path) ?: node.defaultElement()
                doc.putPath(node.path, element)
            }
        }
    }

    private suspend fun readProfileDocument(manager: ClientModConfigManager, profileName: String): SerializeObject {
        val source = manager.profileSource(profileDir(profileName))
        source.load().getOrThrow()
        return source.document ?: error("Configuration document for profile [$profileName] could not be loaded")
    }

    private fun ClientModConfigManager.leafConfigs(): List<Config<*>> = flat.filterIsInstance<Config<*>>()

    private fun Config<*>.defaultElement(): SerializeElement = defaultElementOf(this)

    private fun <C> defaultElementOf(config: Config<C>): SerializeElement = config.serializationOf(config.defaultValue)

    // ---------------------------------------------------------------- 晚注册套用

    private fun scheduleManagerApply(manager: ClientModConfigManager) {
        if (closed) return
        asyncScope.launch {
            val error = mutex.withLock { applyToManagerLocked(manager) }
            if (error != null) reportAsyncError(error)
        }
    }

    /**
     * 把当前选择套用到单个晚注册 manager。
     * manager 尚未 `init()`（global 层不在栈里）时返回 null，等待其 `init()` 后再次登记时套用。
     * @return 需要上报的错误，null 表示成功或等待 init
     */
    private suspend fun applyToManagerLocked(manager: ClientModConfigManager): Throwable? {
        if (manager.sources[GLOBAL_KEY] == null) {
            log.warn("[{}] manager [{}/{}] has not been initialized yet; profile selection will be applied after its init()", id, manager.modId, manager.name)
            return null
        }
        val target = _selection.value
        if (target is ProfileSelection.Custom) {
            val r = loadProfileSource(manager, target.name)
            if (r.isFailure) return r.exceptionOrNull() ?: IllegalStateException("Failed to load profile '${target.name}'")
            commitManager(manager, target, r.getOrThrow())
        } else {
            commitManager(manager, target, null)
        }
        return null
    }

    private fun scheduleParticipantActivate(participant: ProfileParticipant) {
        if (closed) return
        asyncScope.launch {
            val error = mutex.withLock {
                val target = _selection.value
                catching { participant.activate(this@ConfigProfileScope, target) }.getOrElse { Result.failure(it) }.exceptionOrNull()
            }
            if (error != null) reportAsyncError(IllegalStateException("Failed to load profile data for participant '${participant.id}'", error))
        }
    }

    private fun reportAsyncError(error: Throwable) {
        log.error("[$id] profile async apply failed", error)
        val snapshot = synchronized(stateLock) { errorListeners.toList() }
        for (listener in snapshot) runCatching { listener(error) }
    }

    // ---------------------------------------------------------------- 供 UI / 重置按钮

    /** 当前挂在 [manager] 上的自定义档案层；未选中自定义时为 null。 */
    fun activeProfileSource(manager: ClientModConfigManager): LocalFileSource? =
        if (_selection.value is ProfileSelection.Custom) synchronized(stateLock) { mounted[manager] } else null

    /** 把 [config] 从当前生效的自定义档案层摘除（回落到全局）；未选中自定义档案时不做任何事。 */
    fun inheritFromActiveProfile(config: Config<*>) {
        val manager = config.root as? ClientModConfigManager ?: return
        val source = activeProfileSource(manager) ?: return
        config.inherit(source)
    }

    // ---------------------------------------------------------------- token

    private fun tokenOf(selection: ProfileSelection): String = when (selection) {
        ProfileSelection.Global -> TOKEN_GLOBAL
        is ProfileSelection.Custom -> TOKEN_PROFILE_PREFIX + selection.name
    }

    private fun parseToken(token: String): ProfileSelection? {
        val t = token.trim()
        return when {
            t.isEmpty() -> null
            t == TOKEN_GLOBAL -> ProfileSelection.Global
            t.startsWith(TOKEN_PROFILE_PREFIX) -> ProfileSelection.Custom(t.removePrefix(TOKEN_PROFILE_PREFIX))
            else -> null
        }
    }

    private fun readToken(): String? = runCatching {
        val f = tokenFile
        if (Files.isRegularFile(f)) Files.readString(f) else null
    }.getOrNull()

    private fun writeToken(token: String): Result<Unit> = runCatching {
        val f = tokenFile
        Files.createDirectories(f.parent)
        Files.writeString(f, token)
    }

    private fun notifySelectionChanged(from: ProfileSelection, to: ProfileSelection) {
        val snapshot = synchronized(stateLock) { listeners.toList() }
        for (listener in snapshot) {
            runCatching { listener(from, to) }.onFailure { log.error("[$id] profile selection listener failed", it) }
        }
    }

    companion object {
        const val GLOBAL_KEY = "global"
        const val PROFILE_KEY = "profile"

        private const val TOKEN_GLOBAL = "global"
        private const val TOKEN_PROFILE_PREFIX = "profile:"
        private const val ILLEGAL_CHARS = "\\/:*?\"<>|"

        private val RESERVED_NAMES: Set<String> = buildSet {
            addAll(listOf("CON", "PRN", "AUX", "NUL"))
            for (i in 1..9) {
                add("COM$i")
                add("LPT$i")
            }
        }
    }
}
