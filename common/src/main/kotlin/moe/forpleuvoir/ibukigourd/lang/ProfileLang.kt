package moe.forpleuvoir.ibukigourd.lang

import moe.forpleuvoir.ibukigourd.IbukiGourd
import moe.forpleuvoir.ibukigourd.text.MutableText
import moe.forpleuvoir.ibukigourd.text.Translatable

@Suppress("NOTHING_TO_INLINE")
object ProfileLang {

    @PublishedApi
    internal inline fun lang(key: String, vararg args: Any): MutableText =
        Translatable("${IbukiGourd.MOD_ID}.profile.$key", args = args)

    inline val current get() = lang("current")

    inline val global get() = lang("global")

    inline val custom get() = lang("custom")

    inline val dialogTitle get() = lang("dialog_title")

    inline val none get() = lang("none")

    inline val create get() = lang("create")

    inline val createTitle get() = lang("create_title")

    inline val createAction get() = lang("create_action")

    inline val name get() = lang("name")

    inline val nameHint get() = lang("name_hint")

    inline val startFrom get() = lang("start_from")

    inline val startDefaults get() = lang("start_defaults")

    inline val startGlobal get() = lang("start_global")

    inline val startOther get() = lang("start_other")

    inline val startEmpty get() = lang("start_empty")

    inline val startCopyGlobal get() = lang("start_copy_global")

    inline val startDelta get() = lang("start_delta")

    inline val startMerged get() = lang("start_merged")

    inline val sourceTitle get() = lang("source_title")

    inline val createFailed get() = lang("create_failed")

    inline val switchFailed get() = lang("switch_failed")
}
