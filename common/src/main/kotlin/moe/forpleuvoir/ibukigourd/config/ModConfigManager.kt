package moe.forpleuvoir.ibukigourd.config

import moe.forpleuvoir.ibukigourd.util.ModLogger
import moe.forpleuvoir.nebula.config.ConfigManager
import moe.forpleuvoir.nebula.config.persistence.ConfigPersistence

abstract class ModConfigManager(
    val modId: String,
    name: String,
    protected val persistence: context(ModConfigManager)() -> ConfigPersistence
) : ConfigManager(name, LoggerExceptionHandler(ModLogger(name, modId)))
