package moe.forpleuvoir.ibukigourd.config

import kotlinx.coroutines.runBlocking
import moe.forpleuvoir.ibukigourd.config.profile.ConfigProfileScope
import moe.forpleuvoir.ibukigourd.event.events.client.ClientLifecycleEvent
import moe.forpleuvoir.ibukigourd.util.logger
import moe.forpleuvoir.nebula.common.api.Initializable
import moe.forpleuvoir.nebula.common.util.ioLaunch


object ClientModConfigHandler : ModConfigHandler<ClientModConfigManager>, Initializable {

    private val log = logger()

    private val configManagers = LinkedHashMap<String, ClientModConfigManager>()

    private val profileScopes = LinkedHashSet<ConfigProfileScope>()

    override val managers: Iterable<ClientModConfigManager>
        get() = configManagers.values

    override fun register(manager: ClientModConfigManager) {
        configManagers["${manager.modId} -> ${manager.name}"] = manager
    }

    /**
     * 显式登记一个作用域，随客户端启动流程调用 [ConfigProfileScope.restore]。
     * 带 [ClientModConfigManager.profileScope] 的 manager 所属作用域会被自动收集，无需重复登记；
     * 仅含 [moe.forpleuvoir.ibukigourd.config.profile.ProfileParticipant] 的作用域需要在此登记。
     */
    @Suppress("unused")
    fun registerScope(scope: ConfigProfileScope) {
        profileScopes += scope
    }

    override fun init() {
        ClientLifecycleEvent.Starting.register { initManager() }
        ClientLifecycleEvent.Stopping.register { stop() }
        ClientLifecycleEvent.OpenGameMenu.register { clientSave() }
    }

    private fun initManager() {
        log.info("init client mod config")
        managers.forEach { manager ->
            manager.init()
            val scoped = manager.profileScope != null
            if (scoped && manager.sources.writeTarget == null) manager.sources.writeTarget = manager.globalSource
            log.info("[${manager.modId} - ${manager.name}]client config init")
            runBlocking {
                try {
                    manager.load()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    manager.forceSave()
                    log.error("[${manager.modId}] client config load failed", e)
                }
                if (scoped && manager.globalSource.document != null) {
                    manager.materialize(manager.globalSource, missingOnly = true)
                    manager.saveDirty().forEach { (key, e) ->
                        log.error("[${manager.modId}] client config save failed [$key]", e)
                    }
                }
            }
        }
        // 已登记的作用域 + manager 所属作用域，统一恢复上次选择
        val scopes = LinkedHashSet<ConfigProfileScope>()
        scopes += profileScopes
        managers.forEach { it.profileScope?.let(scopes::add) }
        scopes.forEach { scope ->
            runBlocking {
                scope.restore().onFailure { log.error("[${scope.id}] profile restore failed", it) }
            }
        }
    }

    fun stop() {
        log.info("client mod config saving...")
        runBlocking { save() }
    }

    fun clientSave() {
        configManagers.forEach { (key, value) ->
            if (value.savable()) {
                log.info("[{}]auto async save client config...", key)
                val deferred = value.asyncSave()
                ioLaunch {
                    log.info("[$key]async saved client config,saving time:${deferred.await()}")
                }
            }
        }
    }

}