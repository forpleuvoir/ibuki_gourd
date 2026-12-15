package moe.forpleuvoir.ibukigourd.config

import moe.forpleuvoir.ibukigourd.config.profile.ClientConfigProfiles
import moe.forpleuvoir.ibukigourd.platform.PLATFORM
import moe.forpleuvoir.nebula.config.manager.component.configSourceHost
import moe.forpleuvoir.nebula.config.persistence.ConfigPersistence
import moe.forpleuvoir.nebula.config.persistence.yaml
import moe.forpleuvoir.nebula.config.source.ConfigLayerStorage
import moe.forpleuvoir.nebula.config.source.LocalFileSource
import moe.forpleuvoir.nebula.config.util.ConfigUtil
import moe.forpleuvoir.nebula.serialization.base.SerializeObject
import java.io.File
import java.nio.file.Path

abstract class ClientModConfigManager(
    modId: String,
    name: String,
    persistence: context(ModConfigManager)() -> ConfigPersistence = { yaml() }
) : ModConfigManager(modId, name, persistence) {

    /** 全局配置所在目录：`config/<modId>`。 */
    val globalDir: Path get() = File(PLATFORM.getConfigDir(), modId).toPath()

    /** 自定义档案根目录：`config/<modId>/profiles`。 */
    val profilesDir: Path get() = globalDir.resolve("profiles")

    /** 全局层：`config/<modId>/<name>.yml`，Full 全量。 */
    val globalSource: LocalFileSource = LocalFileSource(
        key = ClientConfigProfiles.GLOBAL_KEY,
        fileName = name,
        dir = { globalDir },
        persistence = { persistence() },
        storage = ConfigLayerStorage.Full,
    )

    init {
        configSourceHost(globalSource)
    }

    /** 某自定义档案的层（Sparse）：`config/<modId>/profiles/<转义名>/<name>.yml`。 */
    fun profileSource(profileName: String): LocalFileSource = LocalFileSource(
        key = ClientConfigProfiles.PROFILE_KEY,
        fileName = this.name,
        dir = { profilesDir.resolve(ClientConfigProfiles.escapeName(profileName)) },
        persistence = { persistence() },
        storage = ConfigLayerStorage.Sparse,
    )

    /** 把整份文档写入某自定义档案对应的文件（`profiles/<转义名>/<name>.yml`）。 */
    suspend fun writeProfileDocument(profileName: String, document: SerializeObject) {
        val p = persistence()
        val directory = profilesDir.resolve(ClientConfigProfiles.escapeName(profileName))
        val file = ConfigUtil.configFile(p.wrapFileName(this.name), directory, create = true)
        ConfigUtil.writeToFile(p.encode(document), file)
    }
}
