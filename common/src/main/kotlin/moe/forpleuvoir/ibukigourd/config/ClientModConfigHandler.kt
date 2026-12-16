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

    override val managers: Iterable<ClientModConfigManager>
        get() = configManagers.values

    override fun register(manager: ClientModConfigManager) {
        configManagers["${manager.modId} -> ${manager.name}"] = manager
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
                runCatching {
                    manager.load()
                }.onFailure {
                    manager.forceSave()
                    log.error("[${manager.modId}] client config load failed", it)
                }
                if (scoped && manager.globalSource.document != null) {
                    manager.materialize(manager.globalSource, missingOnly = true)
                    manager.saveDirty().forEach { (key, e) ->
                        log.error("[${manager.modId}] client config save failed [$key]", e)
                    }
                }
            }
        }
        // 所有启用档案的作用域（含只登记了 participant 的 scope）统一恢复上次选择
        val scopes = LinkedHashSet<ConfigProfileScope>()
        managers.forEach { it.profileScope?.let(scopes::add) }
        scopes += ConfigProfileScope.restorableScopes()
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