> Entries for v1.0.0-alpha and earlier are maintained in Chinese only; see `CHANGE_LOG.md`.

v1.2.3
  - **[Build]** `compose-minecraft` bumped to `0.2.6`

v1.2.2
  - **[Config]** Added the missing localization entries for the "Reset to Global Key" option across all bundled languages
  - **[Build]** `compose-minecraft` bumped to `0.2.5`

v1.2.1
  - **[Input]** Mouse wheel directions can now be used as keybinds and key codes; added missing keypad SDL scancodes and fixed localization of mouse side buttons
  - **[UI]** Keybind settings rows now use a two-segment radio button group (capture + extended settings); adapted to compose-minecraft 0.2.4 IME preedit box (preedit text style and theme colors)
  - **[Config]** Cleaned up multi-profile IDE hints and localized creation / switch failure messages; production logs and error messages are now English-only
  - **[Build]** `compose-minecraft` bumped to `0.2.4`

v1.2.0
  - **[Config]** Multi-profile configuration: `ClientModConfigManager` accepts an optional `profileScope`; `ConfigProfileScope` owns profile names, selection, token and directory, with layered Global / Custom profiles (a custom profile stores only overrides and inherits the rest from Global). Supports switching Global / Custom, creating a profile from defaults, Global or another profile (delta or merged), deleting profiles, and holding the reset-to-global key while clicking reset to remove an override back to Global
  - **[Config]** General profile infrastructure: `ProfileParticipant` brings non-config data into the same switch / create / delete transaction, and `ProfileCreateOption` / `ProfileCreateOptionGroup` / `ProfileCreateChoice` / `ProfileText` let participants declare creation options and sources. Failed switches, creations and deletions roll back; corrupt or unreadable profiles are not selected and report an error, and names are validated against illegal characters, Windows reserved names, trailing dots and case-insensitive duplicates
  - **[UI]** Added a profile selector at the bottom of the config sidebar plus profile creation / management dialogs: the creation form renders participant option groups with copy / empty choices and source pickers, animates option colours/scales and source expand/collapse, provides a scrollbar for overflowing options, and keeps Cancel / Create in the `AlertDialog` button slots; reset tooltips reflect the hold-to-global modifier
  - **[Build]** `nebula` upgraded to `0.5.0` with layered configuration and its new value model (`ConfigSource` / `ConfigSourceStack` / `LocalFileSource`, `store` / `serializationOf` / `deserializeValue`, `ValueEquality` / `ValueNormalizer`); excluded the transitive `compose-minecraft` common dependency through `:common` to avoid loader-variant resolution conflicts

v1.1.1-alpha
  - **[Text]** Line wrapping now splits on code points: added the `wrapToLinesByCodePoint` / `wrapToTextLinesByCodePoint` family (with `Text` / `Iterable<String>` / `Iterable<Text>` variants), so surrogate pairs (non-BMP characters such as emoji) are no longer split across two lines and drawn as replacement characters
  - **[Text]** Wrapping width accumulates unit by unit instead of concatenating `toString()` per character, dropping the O(n²) path; a `§` formatting prefix is merged with the character after it into one zero-width unit for width measurement (not merged when followed by a newline or half a surrogate pair); `lineWrapping` `start` / `end` are still char offsets into the original string
  - **[Text]** The old `wrapToLines` / `wrapToTextLines` are marked `@Deprecated`; signatures and behaviour are unchanged, use `*ByCodePoint` in new code
  - **[Behaviour change]** When the first wrapping unit of a line is itself wider than one line, it no longer emits a leading empty line (the old implementation produced `["", unit]`, the new one produces `[unit]`); apart from this, pure-BMP text (including `§` formatting codes and `\n`) wraps exactly as before, element by element
  - **[Build]** `compose-minecraft` bumped to `0.2.2` (adds BlockState-level block rendering) and switched from `compileOnly` to `compileOnlyApi`: it is exposed to downstream modules through `apiElements` at compile time while still being provided by the platform at runtime, so downstream no longer needs to declare the version itself

v1.1.0-alpha
  - Updated to `Minecraft` `26.3` (Fabric API `0.165.0+26.3` / Loader `0.20.1` / Loom `1.19.3` / Fabric Kotlin `1.14.2+kotlin.2.4.21`; NeoForge `26.3.0.99` / moddev `2.0.148` / neoForm `26.3-1` / Kotlin for Forge `6.4.0`; ModMenu `21.0.0`)
  - Toolchain updated to `Kotlin` `2.4.21` / `Gradle` `9.8.2`; `Mixin` `0.8.7` + MixinExtras `0.5.5`
  - **[UI]** `compose-minecraft` updated to `0.2.0` (coordinates `compose_minecraft-<platform>-26.3`), Compose runtime raised to `1.12.2`
  - **[Rendering]** The render stack follows 26.3 to `renderpearl`: `RenderPipeline` / `BlendFunction` / `ColorTargetState` / `PrimitiveTopology` / `GpuFormat` / `GpuTexture` / `FilterMode` and friends moved to `com.mojang.renderpearl.api.*`; custom pipelines bind `BindGroupLayouts.PROJECTION` + `DYNAMIC_TRANSFORMS`
  - **[Rendering]** `position_hsv_color.fsh` / `sokitsu_tint.fsh` adapted to the 26.3 shader constraints: `layout(location = N)` on `in` / `out`, `GL_ARB_separate_shader_objects` enabled, and the `DynamicTransforms` UBO field order is `ModelViewMat, TextureMat, ColorModulator, ModelOffset`
  - **[Input]** The input backend switched to SDL: `Keyboard` / `MouseButton` key codes now use `InputConstants` SDL scancodes and 1-based mouse buttons (left 1 / middle 2 / right 3), plus `KeyCode.fromKey(InputConstants.Key)` dispatching by type; `MouseCursor` uses `CursorTypes` + `Window.selectCursor`
  - **[Input]** Keybind conflict detection compares sets now (order independent, containment counts as a conflict in non-strict mode) and excludes `Keyboard.UNKNOWN`, so unset bindings no longer report conflicts with each other
  - **[Mixin]** `MouseHandler.onMove` injection gained the `xrel` / `yrel` parameters; the `BlitRenderState.<init>` target of `GuiRendererMixin` / `PictureInPictureRendererMixin` now points at renderpearl's `RenderPipeline`; `KeyboardHandlerMixin` uses `InputConstants.PRESS` / `RELEASE` / `REPEAT`
  - **[Engineering]** Gradle wrapper raised to `9.8.2` (Loom 1.19.3 requires >= 9.8.0); the `maven.forpleuvoir.moe/snapshots` repository got a group filter so its 502s no longer break resolution of `net.fabricmc` dependencies
  - **[Breaking]** Dependency coordinates follow the Minecraft version: `moe.forpleuvoir:ibukigourd-<platform>-26.3`
  - **[Breaking]** Keybind codes are SDL scancodes now: bindings stored by name (`key.keyboard.*`) still load, but bindings that landed on `key.keyboard.unknown` during the mismatch are cleared to "unset" and must be set again
