package moe.forpleuvoir.ibukigourd.config.profile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.runBlocking
import moe.forpleuvoir.ibukigourd.IbukiGourd
import moe.forpleuvoir.ibukigourd.config.ClientModConfigHandler
import moe.forpleuvoir.ibukigourd.config.ClientModConfigManager
import moe.forpleuvoir.ibukigourd.platform.PLATFORM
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
import java.util.IdentityHashMap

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

object ClientConfigProfiles {

    const val GLOBAL_KEY = "global"
    const val PROFILE_KEY = "profile"

    private const val TOKEN_GLOBAL = "global"
    private const val TOKEN_PROFILE_PREFIX = "profile:"
    private const val ILLEGAL_CHARS = "\\/:*?\"<>|"

    /** 当前生效的配置；UI 订阅此状态。 */
    var selection: ProfileSelection by mutableStateOf(ProfileSelection.Global)
        private set

    /** 已存在的自定义档案名（升序）。 */
    var profileNames: List<String> by mutableStateOf(emptyList())
        private set

    private class Mounted(val name: String, val source: LocalFileSource)

    private val mounted = IdentityHashMap<ClientModConfigManager, Mounted>()

    private val tokenFile get() = PLATFORM.getConfigDir().toPath().resolve(IbukiGourd.MOD_ID).resolve("selected-profile.txt")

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

    private fun writeToken(token: String) {
        runCatching {
            val f = tokenFile
            Files.createDirectories(f.parent)
            Files.writeString(f, token)
        }
    }

    /** 重新扫描各 manager 的 profiles 目录，刷新可用档案名列表。 */
    fun refresh() {
        val names = LinkedHashSet<String>()
        for (manager in ClientModConfigHandler.managers) {
            val dir = manager.profilesDir
            if (!Files.isDirectory(dir)) continue
            Files.list(dir).use { stream ->
                stream.forEach { p -> if (Files.isDirectory(p)) names += unescapeName(p.fileName.toString()) }
            }
        }
        profileNames = names.sorted()
    }

    /** 启动时调用：读回上次的选择并挂载对应层。 */
    fun restore() {
        refresh()
        val parsed = readToken()?.let(::parseToken)
        val target = when {
            parsed is ProfileSelection.Custom && parsed.name !in profileNames -> ProfileSelection.Global
            parsed != null -> parsed
            else -> ProfileSelection.Global
        }
        apply(target)
        if (parsed != target) writeToken(tokenOf(target))
    }

    fun selectGlobal() {
        if (selection == ProfileSelection.Global) return
        apply(ProfileSelection.Global)
        writeToken(tokenOf(ProfileSelection.Global))
    }

    fun selectProfile(name: String) {
        if (selection == ProfileSelection.Custom(name)) return
        if (name !in profileNames) refresh()
        if (name !in profileNames) return
        apply(ProfileSelection.Custom(name))
        writeToken(tokenOf(ProfileSelection.Custom(name)))
    }

    /** 切换到 [target]：对每个 manager 先落盘旧层，再换覆盖层并重新解析。 */
    private fun apply(target: ProfileSelection) {
        for (manager in ClientModConfigHandler.managers) {
            runBlocking { manager.saveDirty() }
            manager.sources.remove(PROFILE_KEY)
            when (target) {
                ProfileSelection.Global -> {
                    manager.sources.writeTarget = manager.sources[GLOBAL_KEY]
                }
                is ProfileSelection.Custom -> {
                    val source = profileSourceOf(manager, target.name)
                    manager.sources.push(source, 0)
                    manager.sources.writeTarget = source
                }
            }
            manager.resolve()
        }
        selection = target
    }

    private fun profileSourceOf(manager: ClientModConfigManager, name: String): LocalFileSource {
        mounted[manager]?.let { if (it.name == name) return it.source }
        val source = manager.profileSource(name)
        runBlocking { source.load() }
        mounted[manager] = Mounted(name, source)
        return source
    }

    /** 当前挂在指定 manager 上的自定义档案层；未选中自定义档案时为 null。 */
    fun activeProfileSource(manager: ClientModConfigManager): LocalFileSource? =
        if (selection is ProfileSelection.Custom) mounted[manager]?.source else null

    /** 把 [config] 从当前生效的自定义档案层摘除（回落到全局）；未选中自定义档案时不做任何事。 */
    fun inheritFromProfile(config: Config<*>) {
        val manager = config.root as? ClientModConfigManager ?: return
        val source = activeProfileSource(manager) ?: return
        config.inherit(source)
    }

    /** 新建自定义档案并立即选中；名称非法或已存在时返回 false。 */
    fun createProfile(name: String, start: ProfileStart): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed == "." || trimmed == "..") return false
        refresh()
        if (trimmed in profileNames) return false
        for (manager in ClientModConfigHandler.managers) {
            val dir = manager.profilesDir.resolve(escapeName(trimmed))
            runCatching {
                if (start == ProfileStart.Empty) {
                    Files.createDirectories(dir)
                } else {
                    val doc = buildDocument(manager, start)
                    runBlocking { manager.writeProfileDocument(trimmed, doc) }
                }
            }
        }
        refresh()
        if (trimmed !in profileNames) return false
        selectProfile(trimmed)
        return true
    }

    /** 删除自定义档案目录；若正在使用则先回退全局。 */
    fun deleteProfile(name: String) {
        if (selection == ProfileSelection.Custom(name)) {
            apply(ProfileSelection.Global)
            writeToken(tokenOf(ProfileSelection.Global))
        }
        for (manager in ClientModConfigHandler.managers) {
            val dir = manager.profilesDir.resolve(escapeName(name))
            runCatching { if (Files.exists(dir)) dir.toFile().deleteRecursively() }
            if (mounted[manager]?.name == name) mounted.remove(manager)
        }
        refresh()
    }

    private fun buildDocument(manager: ClientModConfigManager, start: ProfileStart): SerializeObject = when (start) {
        ProfileStart.Empty -> SerializeObject()
        ProfileStart.CopyGlobal -> manager.globalSource.document?.deepCopy() ?: SerializeObject()
        ProfileStart.Defaults -> SerializeObject().also { doc ->
            for (node in manager.leafConfigs()) doc.putPath(node.path, node.defaultElement())
        }
        is ProfileStart.FromProfileDelta ->
            readProfileDocument(manager, start.source)?.deepCopy() ?: SerializeObject()
        is ProfileStart.FromProfileMerged -> SerializeObject().also { doc ->
            val src = readProfileDocument(manager, start.source)
            val glob = manager.globalSource.document
            for (node in manager.leafConfigs()) {
                val element = src?.getPath(node.path) ?: glob?.getPath(node.path) ?: node.defaultElement()
                doc.putPath(node.path, element)
            }
        }
    }

    private fun readProfileDocument(manager: ClientModConfigManager, profileName: String): SerializeObject? {
        val source = manager.profileSource(profileName)
        runBlocking { source.load() }
        return source.document
    }

    private fun ClientModConfigManager.leafConfigs(): List<Config<*>> = flat.filterIsInstance<Config<*>>()

    private fun Config<*>.defaultElement(): SerializeElement = defaultElementOf(this)

    private fun <C> defaultElementOf(config: Config<C>): SerializeElement = config.serializationOf(config.defaultValue)
}