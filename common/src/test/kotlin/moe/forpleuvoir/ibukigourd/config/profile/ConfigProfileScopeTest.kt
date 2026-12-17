package moe.forpleuvoir.ibukigourd.config.profile

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import moe.forpleuvoir.ibukigourd.config.ClientModConfigManager
import moe.forpleuvoir.nebula.config.item.configInt
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** [ConfigProfileScope] 的行为测试：opt-in、scope 隔离、切换事务 / 回滚、晚注册套用、token 自愈、名称校验。 */
class ConfigProfileScopeTest {

    private val tempDirs = mutableListOf<Path>()

    private fun tempDir(prefix: String = "ig-profile-"): Path {
        val dir = Files.createTempDirectory(prefix)
        tempDirs.add(dir)
        return dir
    }

    @AfterTest
    fun cleanup() {
        tempDirs.forEach { runCatching { it.toFile().deleteRecursively() } }
    }

    private class TestManager(
        modId: String,
        name: String,
        scope: ConfigProfileScope?,
        private val dir: Path,
    ) : ClientModConfigManager(modId, name, profileScope = scope) {
        override val globalDir: Path get() = dir

        val countConfig = configInt("count", 0)
    }

    /** 模拟 ClientModConfigHandler.initManager 的加载流程（init → load → 补全全局层）。 */
    private suspend fun initAndLoad(manager: ClientModConfigManager) {
        manager.init()
        manager.load()
        if (manager.globalSource.document != null) {
            manager.materialize(manager.globalSource, missingOnly = true)
            manager.saveDirty()
        }
    }

    private suspend fun writeFile(path: Path, text: String) {
        withContext(Dispatchers.IO) {
            path.parent?.let { Files.createDirectories(it) }
            Files.writeString(path, text)
        }
    }

    private suspend fun readFile(path: Path): String = withContext(Dispatchers.IO) { Files.readString(path) }

    private suspend fun await(timeout: Duration = 3.seconds, condition: () -> Boolean) {
        withTimeout(timeout) {
            while (!condition()) delay(10.milliseconds)
        }
    }

    // ---------------------------------------------------------------- 1. opt-in

    @Test
    fun `unscoped manager stays on legacy single file and is not registered to any scope`(): Unit = runBlocking {
        val dir = tempDir("unscoped-")
        val scope = ConfigProfileScope("unscoped-scope", tempDir("unscoped-scope-"))
        val manager = TestManager("modx", "config", null, dir)
        assertNull(manager.profileScope)
        initAndLoad(manager)
        assertFalse(Files.exists(scope.profilesDir))
        assertFalse(Files.exists(scope.tokenFile))
    }

    // ---------------------------------------------------------------- 2. 共享 scope 同名 manager

    @Test
    fun `shared scope namespaces same-name managers by modId and rejects duplicate manager identity`(): Unit = runBlocking {
        val root = tempDir("shared-")
        val scope = ConfigProfileScope("shared", root)
        val a = TestManager("moda", "config", scope, tempDir("shared-a-"))
        val b = TestManager("modb", "config", scope, tempDir("shared-b-"))
        initAndLoad(a)
        initAndLoad(b)
        assertTrue(scope.restore().isSuccess)

        assertTrue(scope.createProfile("PvP", ProfileStart.Defaults).isSuccess)
        val profileDir = scope.profileDir("PvP")
        assertTrue(Files.isRegularFile(profileDir.resolve("moda.config.yml")))
        assertTrue(Files.isRegularFile(profileDir.resolve("modb.config.yml")))
        assertEquals(ProfileSelection.Global, scope.selection.value)

        // 同 scope 同 modId + 同名 的第二个 manager 登记时 fail-fast
        val dup = TestManager("moda", "config", scope, tempDir("shared-dup-"))
        assertFailsWith<IllegalArgumentException> { scope.register(dup) }
    }

    @Test
    fun `registering a manager whose profileScope is another scope throws`() {
        val scopeA = ConfigProfileScope("scope-a", tempDir("sa-"))
        val scopeB = ConfigProfileScope("scope-b", tempDir("sb-"))
        val manager = TestManager("moda", "config", scopeA, tempDir("sa-cfg-"))
        assertFailsWith<IllegalArgumentException> { scopeB.register(manager) }
    }

    // ---------------------------------------------------------------- 3. restore 失败 + token 自愈

    @Test
    fun `restore failure keeps Global and a no-op selectGlobal rewrites stale token`(): Unit = runBlocking {
        val root = tempDir("corrupt-")
        val scope = ConfigProfileScope("corrupt", root)
        val manager = TestManager("moda", "config", scope, tempDir("corrupt-global-"))
        initAndLoad(manager)

        val bad = scope.profileDir("bad")
        writeFile(bad.resolve("moda.config.yml"), "count: [1, 2")
        writeFile(scope.tokenFile, "profile:bad")

        assertTrue(scope.restore().isFailure)
        assertEquals(ProfileSelection.Global, scope.selection.value)
        assertEquals("profile:bad", readFile(scope.tokenFile))
        assertNull(scope.activeProfileSource(manager))

        // 选择已是 Global → 命中 no-op 分支，但仍应把 token 修回 global
        assertTrue(scope.selectGlobal().isSuccess)
        assertEquals(ProfileSelection.Global, scope.selection.value)
        assertEquals("global", readFile(scope.tokenFile))
    }

    // ---------------------------------------------------------------- 4. 晚注册套用当前选择

    @Test
    fun `late registered manager and participant receive the current selection`(): Unit = runBlocking {
        val scope = ConfigProfileScope("late", tempDir("late-"))
        val a = TestManager("moda", "config", scope, tempDir("late-a-"))
        initAndLoad(a)
        assertTrue(scope.restore().isSuccess)
        assertTrue(scope.createProfile("P", ProfileStart.Defaults).isSuccess)
        // 在 P 里写一个与全局不同的值
        assertTrue(scope.selectProfile("P").isSuccess)
        a.countConfig.setValue(7)
        assertTrue(scope.selectGlobal().isSuccess)
        assertTrue(scope.selectProfile("P").isSuccess)
        assertEquals(7, a.countConfig.getValue())

        // 晚注册 manager：init 时自动登记，异步套用当前选择（挂上 P 的档案层）
        val b = TestManager("modb", "config", scope, tempDir("late-b-"))
        initAndLoad(b)
        await { scope.activeProfileSource(b) != null }
        // 既有档案里没有 b 的条目 → 继承全局（0）
        assertEquals(0, b.countConfig.getValue())
        // 在 P 下写入 b 的值 → 落到 b 的档案层文件；切全局/切回 P 值随之变化
        b.countConfig.setValue(9)
        assertEquals(9, b.countConfig.getValue())
        // 切回全局时先把脏层写盘 → b 的档案文件生成
        assertTrue(scope.selectGlobal().isSuccess)
        assertEquals(0, b.countConfig.getValue())
        assertTrue(Files.isRegularFile(scope.profileDir("P").resolve("modb.config.yml")))
        assertTrue(scope.selectProfile("P").isSuccess)
        assertEquals(9, b.countConfig.getValue())

        // 晚注册 participant：异步 activate 当前选择
        val seen = mutableListOf<ProfileSelection>()
        val participant = object : ProfileParticipant {
            override val id = "late-participant"
            override suspend fun saveCurrent(scope: ConfigProfileScope) = Result.success(Unit)
            override suspend fun activate(scope: ConfigProfileScope, target: ProfileSelection): Result<Unit> {
                synchronized(seen) { seen.add(target) }
                return Result.success(Unit)
            }
            override suspend fun create(scope: ConfigProfileScope, profile: String, choice: ProfileCreateChoice?) = Result.success(Unit)
            override suspend fun delete(scope: ConfigProfileScope, profile: String) = Result.success(Unit)
        }
        scope.register(participant)
        await { synchronized(seen) { ProfileSelection.Custom("P") in seen } }
    }

    // ---------------------------------------------------------------- 5. participant 失败回滚

    @Test
    fun `participant activate failure rolls back manager stack and re-activates previous selection`(): Unit = runBlocking {
        val scope = ConfigProfileScope("rollback", tempDir("rollback-"))
        val manager = TestManager("moda", "config", scope, tempDir("rollback-global-"))
        initAndLoad(manager)
        val calls = mutableListOf<String>()
        var failOn: ProfileSelection? = null
        val participant = object : ProfileParticipant {
            override val id = "p"
            override suspend fun saveCurrent(scope: ConfigProfileScope): Result<Unit> {
                synchronized(calls) { calls.add("save") }
                return Result.success(Unit)
            }
            override suspend fun activate(scope: ConfigProfileScope, target: ProfileSelection): Result<Unit> {
                synchronized(calls) { calls.add("activate:$target") }
                return if (target == failOn) Result.failure(IllegalStateException("boom")) else Result.success(Unit)
            }
            override suspend fun create(scope: ConfigProfileScope, profile: String, choice: ProfileCreateChoice?) = Result.success(Unit)
            override suspend fun delete(scope: ConfigProfileScope, profile: String) = Result.success(Unit)
        }
        scope.register(participant)
        assertTrue(scope.restore().isSuccess)
        assertTrue(scope.createProfile("P", ProfileStart.Defaults).isSuccess)
        assertTrue(scope.selectProfile("P").isSuccess)
        manager.countConfig.setValue(7)
        assertEquals(7, manager.countConfig.getValue())
        assertTrue(scope.selectGlobal().isSuccess)
        assertEquals(0, manager.countConfig.getValue())

        failOn = ProfileSelection.Custom("P")
        val r = scope.selectProfile("P")
        assertTrue(r.isFailure)
        assertEquals(ProfileSelection.Global, scope.selection.value)
        assertEquals(0, manager.countConfig.getValue())
        assertNull(scope.activeProfileSource(manager))
        // 回滚：已激活者 + 失败的 participant 本身都重新 activate(Global)
        // 调用序列：restore→Global(1)、切 P→P、切 Global(2)、失败的 P→Custom(P)+失败者回滚 Global(3)
        val snapshot = synchronized(calls) { calls.toList() }
        assertEquals(3, snapshot.count { it == "activate:Global" }, "calls=$snapshot")
        assertEquals("activate:Global", snapshot.last(), "calls=$snapshot")
    }

    // ---------------------------------------------------------------- 5b. createProfile 失败回滚

    @Test
    fun `createProfile failure rolls back the failed participant itself and earlier ones`(): Unit = runBlocking {
        val scope = ConfigProfileScope("create-rollback", tempDir("cr-"))
        val manager = TestManager("moda", "config", scope, tempDir("cr-global-"))
        initAndLoad(manager)
        val deleted = mutableListOf<String>()
        var failCreate = false
        fun participant(id: String) = object : ProfileParticipant {
            override val id = id
            override suspend fun saveCurrent(scope: ConfigProfileScope) = Result.success(Unit)
            override suspend fun activate(scope: ConfigProfileScope, target: ProfileSelection) = Result.success(Unit)
            override suspend fun create(scope: ConfigProfileScope, profile: String, choice: ProfileCreateChoice?): Result<Unit> =
                if (failCreate && id == "second") Result.failure(IllegalStateException("create-boom")) else Result.success(Unit)

            override suspend fun delete(scope: ConfigProfileScope, profile: String): Result<Unit> {
                synchronized(deleted) { deleted.add("$id:$profile") }
                if (id == "second") throw IllegalStateException("rollback-boom")
                return Result.success(Unit)
            }
        }
        scope.register(participant("first"))
        scope.register(participant("second"))
        assertTrue(scope.restore().isSuccess)
        failCreate = true

        val r = scope.createProfile("P", ProfileStart.Empty)
        assertTrue(r.isFailure)
        // 失败者本身先 delete，再回滚之前 create 成功的参与者
        assertEquals(listOf("second:P", "first:P"), synchronized(deleted) { deleted.toList() })
        // 回滚错误作为 suppressed 附在主错误上
        val failure = r.exceptionOrNull()
        assertNotNull(failure)
        assertTrue(failure.suppressed.any { it.message == "rollback-boom" }, "suppressed=${failure.suppressed.toList()}")
        assertFalse(Files.exists(scope.profileDir("P")))
        assertTrue("P" !in scope.profileNames.value)
    }
    // ---------------------------------------------------------------- 5c. 参与者创建选项

    @Test
    fun `participants declare create options and each receives its own choice`(): Unit = runBlocking {
        val scope = ConfigProfileScope("options", tempDir("opt-"))
        val manager = TestManager("moda", "config", scope, tempDir("opt-global-"))
        initAndLoad(manager)
        val received = mutableMapOf<String, ProfileCreateChoice?>()
        fun participant(id: String) = object : ProfileParticipant {
            override val id = id
            override fun createOptions() = ProfileCreateOptionGroup(
                title = ProfileText.Literal(id),
                options = listOf(
                    ProfileCreateOption("copy", ProfileText.Literal("复制"), needsSource = true),
                    ProfileCreateOption("empty", ProfileText.Literal("空")),
                ),
            )

            override suspend fun saveCurrent(scope: ConfigProfileScope) = Result.success(Unit)
            override suspend fun activate(scope: ConfigProfileScope, target: ProfileSelection) = Result.success(Unit)
            override suspend fun create(scope: ConfigProfileScope, profile: String, choice: ProfileCreateChoice?): Result<Unit> {
                synchronized(received) { received["$id:$profile"] = choice }
                return Result.success(Unit)
            }

            override suspend fun delete(scope: ConfigProfileScope, profile: String) = Result.success(Unit)
        }
        scope.register(participant("tasks"))
        scope.register(participant("events"))
        assertTrue(scope.restore().isSuccess)

        // 表单渲染条目：按登记顺序，每个参与者一组
        val entries = scope.createOptionEntries()
        assertEquals(listOf("tasks", "events"), entries.map { it.participantId })
        assertEquals(ProfileText.Literal("tasks"), entries[0].group.title)
        assertEquals(listOf("copy", "empty"), entries[0].group.options.map { it.id })
        assertTrue(entries[0].group.options.first().needsSource)

        assertTrue(scope.createProfile("P", ProfileStart.Defaults).isSuccess)
        // 未提供选择的参与者收到 null
        assertNull(received["tasks:P"])

        val choices = mapOf(
            "tasks" to ProfileCreateChoice("copy", ProfileSelection.Global),
            "events" to ProfileCreateChoice("empty"),
        )
        assertTrue(scope.createProfile("Q", ProfileStart.Defaults, choices).isSuccess)
        assertEquals(ProfileCreateChoice("copy", ProfileSelection.Global), received["tasks:Q"])
        assertEquals(ProfileCreateChoice("empty", null), received["events:Q"])

        // 选项 id 不存在 / 需要来源却没给 / 来源档案不存在 → 失败且不创建目录
        assertTrue(scope.createProfile("R1", ProfileStart.Empty, mapOf("tasks" to ProfileCreateChoice("nope"))).isFailure)
        assertTrue(scope.createProfile("R2", ProfileStart.Empty, mapOf("tasks" to ProfileCreateChoice("copy"))).isFailure)
        assertTrue(
            scope.createProfile(
                "R3",
                ProfileStart.Empty,
                mapOf("tasks" to ProfileCreateChoice("copy", ProfileSelection.Custom("ghost"))),
            ).isFailure
        )
        for (n in listOf("R1", "R2", "R3")) {
            assertFalse(Files.exists(scope.profileDir(n)), "$n should not be created")
            assertTrue(n !in scope.profileNames.value)
        }
        // 来源为已有档案时通过校验并原样传给参与者
        val fromExisting = mapOf("tasks" to ProfileCreateChoice("copy", ProfileSelection.Custom("P")))
        assertTrue(scope.createProfile("S", ProfileStart.Empty, fromExisting).isSuccess)
        assertEquals(ProfileCreateChoice("copy", ProfileSelection.Custom("P")), received["tasks:S"])
    }

    @Test
    fun `participants without declared options are omitted from form and receive null choice`(): Unit = runBlocking {
        val scope = ConfigProfileScope("no-options", tempDir("noopt-"))
        val manager = TestManager("moda", "config", scope, tempDir("noopt-global-"))
        initAndLoad(manager)
        var called = false
        var received: ProfileCreateChoice? = ProfileCreateChoice("stale")
        val participant = object : ProfileParticipant {
            override val id = "plain"
            override suspend fun saveCurrent(scope: ConfigProfileScope) = Result.success(Unit)
            override suspend fun activate(scope: ConfigProfileScope, target: ProfileSelection) = Result.success(Unit)
            override suspend fun create(scope: ConfigProfileScope, profile: String, choice: ProfileCreateChoice?): Result<Unit> {
                called = true
                received = choice
                return Result.success(Unit)
            }

            override suspend fun delete(scope: ConfigProfileScope, profile: String) = Result.success(Unit)
        }
        scope.register(participant)
        assertTrue(scope.restore().isSuccess)
        assertTrue(scope.createOptionEntries().isEmpty())
        assertTrue(scope.createProfile("P", ProfileStart.Defaults).isSuccess)
        assertTrue(called)
        assertNull(received)
    }
    // ---------------------------------------------------------------- 6. 幽灵档案（缓存残留）

    @Test
    fun `deleted profile directory cannot be selected even if name was cached`(): Unit = runBlocking {
        val scope = ConfigProfileScope("ghost", tempDir("ghost-"))
        val manager = TestManager("moda", "config", scope, tempDir("ghost-global-"))
        initAndLoad(manager)
        assertTrue(scope.restore().isSuccess)
        assertTrue(scope.createProfile("P", ProfileStart.Defaults).isSuccess)
        scope.profileDir("P").toFile().deleteRecursively()
        assertTrue(scope.selectProfile("P").isFailure)
        assertEquals(ProfileSelection.Global, scope.selection.value)
        assertEquals("global", readFile(scope.tokenFile))
    }

    @Test
    fun `concurrent refresh and selection keep selection and token consistent`(): Unit = runBlocking {
        val scope = ConfigProfileScope("concurrent", tempDir("concurrent-"))
        val manager = TestManager("moda", "config", scope, tempDir("concurrent-global-"))
        initAndLoad(manager)
        assertTrue(scope.restore().isSuccess)
        assertTrue(scope.createProfile("P", ProfileStart.Empty).isSuccess)
        coroutineScope {
            repeat(10) { launch(Dispatchers.IO) { scope.refresh() } }
            launch(Dispatchers.IO) { scope.selectProfile("P") }
            launch(Dispatchers.IO) { scope.selectGlobal() }
            launch(Dispatchers.IO) { scope.selectProfile("P") }
        }
        val sel = scope.selection.value
        val expectedToken = if (sel is ProfileSelection.Custom) "profile:${sel.name}" else "global"
        assertEquals(expectedToken, readFile(scope.tokenFile))
        assertEquals(setOf("P"), scope.profileNames.value.toSet())
    }

    // ---------------------------------------------------------------- 6b. 监听器

    @Test
    fun `selection and async error listeners notify and can unsubscribe`(): Unit = runBlocking {
        val scope = ConfigProfileScope("listeners", tempDir("listeners-"))
        val manager = TestManager("moda", "config", scope, tempDir("listeners-global-"))
        initAndLoad(manager)
        assertTrue(scope.restore().isSuccess)
        assertTrue(scope.createProfile("P", ProfileStart.Empty).isSuccess)

        val events = mutableListOf<String>()
        val unsubscribe = scope.onSelectionChanged { from, to ->
            synchronized(events) { events.add("$from->$to") }
        }
        assertTrue(scope.selectProfile("P").isSuccess)
        assertEquals(
            listOf("${ProfileSelection.Global}->${ProfileSelection.Custom("P")}"),
            synchronized(events) { events.toList() },
        )
        unsubscribe()
        assertTrue(scope.selectGlobal().isSuccess)
        assertEquals(1, synchronized(events) { events.size })

        var asyncError: Throwable? = null
        val unsubscribeError = scope.onAsyncError { synchronized(events) { asyncError = it } }
        scope.register(object : ProfileParticipant {
            override val id = "faulty"
            override suspend fun saveCurrent(scope: ConfigProfileScope) = Result.success(Unit)
            override suspend fun activate(scope: ConfigProfileScope, target: ProfileSelection): Result<Unit> =
                Result.failure(IllegalStateException("activate-boom"))

            override suspend fun create(scope: ConfigProfileScope, profile: String, choice: ProfileCreateChoice?) = Result.success(Unit)
            override suspend fun delete(scope: ConfigProfileScope, profile: String) = Result.success(Unit)
        })
        await { synchronized(events) { asyncError != null } }
        val err = synchronized(events) { asyncError }
        assertNotNull(err)
        assertEquals("activate-boom", err.cause?.message)
        assertEquals(true, err.message?.contains("faulty"), "message=${err.message}")
        unsubscribeError()
    }
    // ---------------------------------------------------------------- 7. 名称校验

    @Test
    fun `profile name validation rejects reserved names trailing dot and case-insensitive duplicates`(): Unit = runBlocking {
        val scope = ConfigProfileScope("names", tempDir("names-"))
        val manager = TestManager("moda", "config", scope, tempDir("names-global-"))
        initAndLoad(manager)
        assertTrue(scope.restore().isSuccess)
        assertTrue(scope.createProfile("PvP", ProfileStart.Empty).isSuccess)
        assertTrue(scope.createProfile("pvp", ProfileStart.Empty).isFailure)
        assertTrue(scope.createProfile("CON", ProfileStart.Empty).isFailure)
        assertTrue(scope.createProfile("com1", ProfileStart.Empty).isFailure)
        assertTrue(scope.createProfile("bad.", ProfileStart.Empty).isFailure)
        assertTrue(scope.createProfile("   ", ProfileStart.Empty).isFailure)
        assertTrue(scope.createProfile("a/b", ProfileStart.Empty).isFailure)
        assertEquals(listOf("PvP"), scope.profileNames.value)
    }
}