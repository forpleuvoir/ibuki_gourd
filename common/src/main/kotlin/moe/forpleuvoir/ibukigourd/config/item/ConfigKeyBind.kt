package moe.forpleuvoir.ibukigourd.config.item

import androidx.compose.runtime.getValue
import moe.forpleuvoir.ibukigourd.config.translateText
import moe.forpleuvoir.ibukigourd.config.translateTextWithParent
import moe.forpleuvoir.ibukigourd.input.InputHandler
import moe.forpleuvoir.ibukigourd.input.KeyCode
import moe.forpleuvoir.ibukigourd.input.Keybind
import moe.forpleuvoir.ibukigourd.input.KeybindSetting
import moe.forpleuvoir.ibukigourd.lang.IGLang
import moe.forpleuvoir.ibukigourd.text.Literal
import moe.forpleuvoir.ibukigourd.text.appendLTRArrow
import moe.forpleuvoir.ibukigourd.ui.configwrapper.asDerivedState
import moe.forpleuvoir.ibukigourd.ui.sokitsu.Text
import moe.forpleuvoir.ibukigourd.ui.sokitsu.toast.ToastHandler
import moe.forpleuvoir.ibukigourd.ui.sokitsu.toast.ToastStrategy
import moe.forpleuvoir.nebula.common.api.Matchable
import moe.forpleuvoir.nebula.common.util.checkType
import moe.forpleuvoir.nebula.common.util.requireKey
import moe.forpleuvoir.nebula.common.util.requireType
import moe.forpleuvoir.nebula.config.Config
import moe.forpleuvoir.nebula.config.ValueEquality
import moe.forpleuvoir.nebula.config.ConfigGroup
import moe.forpleuvoir.nebula.config.config
import moe.forpleuvoir.nebula.config.pathWithRoot
import moe.forpleuvoir.nebula.serialization.DeserializationException
import moe.forpleuvoir.nebula.serialization.Serde
import moe.forpleuvoir.nebula.serialization.base.SerializeElement
import moe.forpleuvoir.nebula.serialization.base.SerializeObject
import moe.forpleuvoir.nebula.serialization.base.SerializePrimitive
import moe.forpleuvoir.nebula.serialization.base.builder.build
import moe.forpleuvoir.nebula.serialization.codec.Codec

class ToggleKeybind(
    val keybind: Keybind,
    var enabled: Boolean
) : Serde, Matchable<Regex> {

    override fun serialization(): SerializeElement = SerializeObject.build {
        "keybind" to keybind.serialization()
        "enabled" to enabled
    }

    override fun deserialization(data: SerializeElement) = DeserializationException.runCatching {
        data.checkType<SerializeObject, Unit> { obj ->
            keybind.deserialization(obj.requireKey("keybind").requireType<SerializeObject>())
            enabled = Codec.boolean.deserialization(obj.requireKey("enabled").requireType<SerializePrimitive>()).getOrThrow()
        }
    }.getOrThrow()

    override fun matched(target: Regex): Boolean =
        keybind matched target || target.containsMatchIn(enabled.toString())

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as ToggleKeybind

        if (enabled != other.enabled) return false
        if (keybind != other.keybind) return false

        return true
    }

    override fun hashCode(): Int {
        var result = enabled.hashCode()
        result = 31 * result + keybind.hashCode()
        return result
    }


}

class ConfigKeybind(
    name: String,
    defaultValue: Keybind
) : Config<Keybind>(name, Keybind(defaultValue), equality = ValueEquality.Structural) {

    private val keybind: Keybind = Keybind(this.defaultValue)

    private var storing = false

    override fun getValue(): Keybind = keybind

    override fun store(value: Keybind) {
        storing = true
        try {
            keybind.setFrom(value, false)
        } finally {
            storing = false
        }
    }

    override fun serializationOf(value: Keybind): SerializeElement = value.serialization()

    override fun deserializeValue(element: SerializeElement): Keybind =
        Keybind(defaultValue).also { it.deserialization(element) }

    override fun init() {
        super.init()
        InputHandler.register(keybind)
        keybind.name = (this.parent?.translateText?.appendLTRArrow() ?: Literal()).append(this.translateText)
        keybind.observe {
            if (!storing) this.notifyChange()
        }
    }
}

context(group: ConfigGroup)
fun configKeybind(name: String, defaultValue: Keybind) = group.addConfig(ConfigKeybind(name, defaultValue))

context(group: ConfigGroup)
fun configKeybind(name: String, vararg defaultKeys: KeyCode, setting: KeybindSetting = KeybindSetting(), action: Keybind.() -> Unit) =
    group.addConfig(ConfigKeybind(name, Keybind(*defaultKeys, defaultSetting = setting, action = action)))


class ConfigToggleKeybind(
    name: String,
    defaultEnabled: Boolean,
    defaultKeybind: Keybind,
    private val onSwitch: ConfigToggleKeybind.() -> Unit
) : Config<ToggleKeybind>(
    name,
    ToggleKeybind(Keybind(defaultKeybind), defaultEnabled),
    equality = ValueEquality.Structural
) {

    private val current: ToggleKeybind = ToggleKeybind(Keybind(this.defaultValue.keybind), this.defaultValue.enabled)

    private var storing = false

    override fun getValue(): ToggleKeybind = current

    override fun store(value: ToggleKeybind) {
        storing = true
        try {
            current.enabled = value.enabled
            current.keybind.setFrom(value.keybind, false)
        } finally {
            storing = false
        }
    }

    override fun serializationOf(value: ToggleKeybind): SerializeElement = value.serialization()

    override fun deserializeValue(element: SerializeElement): ToggleKeybind =
        ToggleKeybind(Keybind(defaultValue.keybind), defaultValue.enabled).also { it.deserialization(element) }

    override fun init() {
        super.init()
        current.keybind.apply {
            action = {
                toggle()
                onSwitch()
            }
            InputHandler.register(this)
            name = (this@ConfigToggleKeybind.parent?.translateText?.appendLTRArrow() ?: Literal()).append(translateText)
            observe {
                if (!storing) this@ConfigToggleKeybind.notifyChange()
            }
        }
    }

    inline var enabled: Boolean
        get() = getValue().enabled
        set(value) {
            if (value != enabled) toggle()
        }

    inline val keybind: Keybind get() = getValue().keybind

    fun toggle() {
        getValue().enabled = !enabled
        notifyChange()
    }
}

/**
 * 开关式快捷键的默认反馈：以「配置路径」为 tag 弹一条提示，内容为「所属组 → 配置名 : 开 / 关」。
 *
 * tag 相同即复用同一条提示（`ToastStrategy.Tagged.Refresh` 只刷新时长、不替换内容），
 * 所以内容必须读 [asDerivedState] 的实时值 —— 否则连按同一个快捷键时，第二次显示的还是上一次的状态。
 */
private fun ConfigToggleKeybind.showSwitchToast() {
    val config = this
    ToastHandler.showContent(strategy = ToastStrategy.Tagged.Refresh("toggle_keybind:${pathWithRoot}")) {
        val enabled by config.asDerivedState { it.enabled }
        Text(config.translateTextWithParent(1, " → ").append(" : ").append(IGLang.Misc.coloredSwitch(enabled)))
    }
}

context(group: ConfigGroup)
fun configToggleKeybind(
    name: String,
    defaultEnabled: Boolean,
    defaultValue: Keybind,
    onSwitch: ConfigToggleKeybind.() -> Unit = { showSwitchToast() },
) =
    group.addConfig(ConfigToggleKeybind(name, defaultEnabled, defaultValue, onSwitch))

context(group: ConfigGroup)
fun configToggleKeybind(
    name: String,
    defaultEnabled: Boolean,
    vararg defaultKeys: KeyCode,
    setting: KeybindSetting = KeybindSetting(),
    onSwitch: ConfigToggleKeybind.() -> Unit = { showSwitchToast() },
) =
    group.addConfig(ConfigToggleKeybind(name, defaultEnabled, Keybind(*defaultKeys, defaultSetting = setting), onSwitch))


context(group: ConfigGroup)
fun configKeyCode(name: String, defaultValue: KeyCode) =
    config(name, defaultValue, KeyCode)
