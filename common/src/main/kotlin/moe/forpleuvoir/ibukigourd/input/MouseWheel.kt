package moe.forpleuvoir.ibukigourd.input

import moe.forpleuvoir.ibukigourd.text.MutableText
import moe.forpleuvoir.ibukigourd.text.Translatable
import moe.forpleuvoir.ibukigourd.text.plainText
import kotlin.math.abs

/**
 * 鼠标滚轮方向键码。`code` 为负值，不与键盘 scancode、鼠标按键号重叠。
 * 每次有效滚动按一次瞬时“按下 + 松开”派发，可被快捷键与按键设置捕获；
 * 依赖按住状态的触发模式（WhilePressed / LongPress / WhileLongPressed）不会触发。
 */
enum class MouseWheel(override val code: Int, val key: String) : KeyCode {
    UP(-1, "up"),
    DOWN(-2, "down"),
    LEFT(-3, "left"),
    RIGHT(-4, "right");

    companion object {

        private val translationKeyMap: Map<String, MouseWheel> by lazy {
            entries.associateBy { it.translationKey }
        }

        /**
         * 按滚动量解析方向：幅度大的轴优先，两轴幅度相等时取纵向；
         * 纵向正值向上、横向正值向右（与 SDL / MC 滚轮事件符号一致）。
         *
         * @return 两个方向滚动量均为 0 时返回 null
         */
        @JvmStatic
        fun fromScroll(xoffset: Double, yoffset: Double): MouseWheel? {
            if (xoffset == 0.0 && yoffset == 0.0) return null
            return when {
                abs(yoffset) >= abs(xoffset) -> if (yoffset > 0) UP else DOWN
                xoffset > 0                 -> RIGHT
                else                        -> LEFT
            }
        }

        @JvmStatic
        fun fromTranslationKey(translationKey: String): MouseWheel? = translationKeyMap[translationKey]
    }

    override val translationKey: String get() = "ibukigourd.input.mouse_wheel.$key"

    private val _keyNameText: MutableText by lazy { Translatable(translationKey, name) }

    override val keyNameText: MutableText
        get() = _keyNameText.copy()

    override val keyName: String by lazy { _keyNameText.plainText }
}
