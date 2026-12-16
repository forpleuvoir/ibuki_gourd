package moe.forpleuvoir.ibukigourd.config

import moe.forpleuvoir.ibukigourd.config.profile.ConfigProfileScope
import moe.forpleuvoir.ibukigourd.platform.PLATFORM
import moe.forpleuvoir.nebula.config.manager.component.configSourceHost
import moe.forpleuvoir.nebula.config.manager.component.localFileConfig
import moe.forpleuvoir.nebula.config.persistence.ConfigPersistence
import moe.forpleuvoir.nebula.config.persistence.yaml
import moe.forpleuvoir.nebula.config.source.ConfigLayerStorage
import moe.forpleuvoir.nebula.config.source.LocalFileSource
import moe.forpleuvoir.nebula.config.util.ConfigUtil
import moe.forpleuvoir.nebula.serialization.base.SerializeObject
import java.io.File
import java.nio.file.Path

/**
 * 客户端配置管理器。
 *
 * @param profileScope 档案作用域；null 时不启用多档案（单文件模式：`config/[modId]/[name].yml`，与 1.1.x 一致）
 */
abstract class ClientModConfigManager(
    modId: String,
    name: String,
    persistence: context(ModConfigManager)() -> ConfigPersistence = { yaml() },
    val profileScope: ConfigProfileScope? = null,
) : ModConfigManager(modId, name, persistence) {

    /** 配置所在目录：`config/[modId]`。 */
    open val globalDir: Path get() = File(PLATFORM.getConfigDir(), modId).toPath()

    /** 全局层：`config/[modId]/[name].yml`，Full 全量（仅启用档案时使用）。 */
    val globalSource: LocalFileSource = LocalFileSource(
        key = ConfigProfileScope.GLOBAL_KEY,
        fileName = name,
        dir = { globalDir },
        persistence = { persistence() },
        storage = ConfigLayerStorage.Full,
    )

    init {
        val scope = profileScope
        if (scope == null) {
            localFileConfig({ globalDir }, { persistence() })
        } else {
            configSourceHost(globalSource)
        }
    }

    override fun init() {
        super.init()
        profileScope?.register(this)
    }

    /** 档案文件名（不含扩展名）：`[modId].[name]`，同一 scope 内不同 mod 的同名 manager 不冲突。 */
    val profileFileBaseName: String get() = "$modId.$name"

    /** [profileDir] 目录下本 manager 的档案层（Sparse）。 */
    fun profileSource(profileDir: Path): LocalFileSource = LocalFileSource(
        key = ConfigProfileScope.PROFILE_KEY,
        fileName = profileFileBaseName,
        dir = { profileDir },
        persistence = { persistence() },
        storage = ConfigLayerStorage.Sparse,
    )

    /** 把整份文档写入 [profileDir] 下本 manager 的档案文件。 */
    suspend fun writeProfileDocument(profileDir: Path, document: SerializeObject) {
        val p = persistence()
        val file = ConfigUtil.configFile(p.wrapFileName(profileFileBaseName), profileDir, create = true)
        ConfigUtil.writeToFile(p.encode(document), file)
    }
}
