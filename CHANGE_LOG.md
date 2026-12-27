v1.2.3
  - **【构建】**`compose-minecraft` 升至 `0.2.6`

v1.2.2
  - **【配置】**补全配置页「恢复全局按键」的语言条目（覆盖仓库内全部语言文件）
  - **【构建】**`compose-minecraft` 升至 `0.2.5`

v1.2.1
  - **【输入】**支持鼠标滚轮方向作为快捷键与按键键码；补齐小键盘缺失的 SDL scancode，修正鼠标侧键的本地化显示
  - **【界面】**快捷键配置行改用两段单选按钮组（捕获 + 扩展设置）；适配 compose-minecraft 0.2.4 输入法预编辑框（预编辑文本样式与主题配色）
  - **【配置】**清理多档案实现的 IDE 提示并本地化创建/切换失败文案；生产日志与错误消息统一为英文
  - **【构建】**`compose-minecraft` 升至 `0.2.4`

v1.2.0
  - **【配置】**多档案配置：`ClientModConfigManager` 新增可选 `profileScope`，`ConfigProfileScope` 独立管理档案名、当前选择、token 与目录，支持全局 / 自定义两层（自定义档案只保存覆盖项，其余继承全局）；支持全局、自定义切换，新建时可选默认值 / 全局 / 其他档案（增量或合并），删除档案，以及按住恢复全局键点重置把当前项从自定义档案摘除回全局
  - **【配置】**通用档案设施：`ProfileParticipant` 可把非配置树数据纳入同一切换 / 新建 / 删除事务；`ProfileCreateOption` / `ProfileCreateOptionGroup` / `ProfileCreateChoice` / `ProfileText` 供参与者声明创建选项与来源。切换、新建、删除失败时回滚；损坏或读取失败的档案不会被选中并会报错；名称校验覆盖非法字符、Windows 保留名、尾随点与大小写不敏感重名
  - **【界面】**配置页左下新增档案选择器与创建 / 管理弹窗：创建表单按参与者选项展示「复制 / 空」与来源选择，选项颜色/缩放及来源展开/收起带切换动画，选项过多时可滚动，取消 / 新建固定在 `AlertDialog` 底部按钮区；重置按钮的提示会按是否按住恢复全局键显示不同文案
  - **【构建】**`nebula` 升至 `0.5.0` 并适配分层配置与新的配置值模型（`ConfigSource` / `ConfigSourceStack` / `LocalFileSource`，`store` / `serializationOf` / `deserializeValue`，`ValueEquality` / `ValueNormalizer`）；排除经 `:common` 传递的 `compose-minecraft` common 依赖，避免加载器变体解析冲突

v1.1.1-alpha
  - **【文本】**折行改按码位（code point）拆分：新增 `wrapToLinesByCodePoint` / `wrapToTextLinesByCodePoint` 系列（含 `Text` / `Iterable<String>` / `Iterable<Text>` 变体），代理对（emoji 等非 BMP 字符）不再被拆到两行渲染成替换字符
  - **【文本】**折行宽度改为逐单位累加，去掉每字符 `toString()` 拼接的 O(n²)；`§` 格式化前缀与其后一个字符合成一个零宽单位参与宽度判断（其后是换行或代理对半区时不合并）；`lineWrapping` 的 `start` / `end` 仍是原字符串的 char 偏移
  - **【文本】**旧 `wrapToLines` / `wrapToTextLines` 标 `@Deprecated`，签名与行为不变，新代码请用 `*ByCodePoint`
  - **【行为变更】**每行首个折行单位自身就超过单行宽度时，不再先产出一个空行（旧实现得 `["", 单位]`，新实现得 `[单位]`）；除这一条外，纯 BMP 文本（含 `§` 格式化码与 `\n`）的折行结果与旧实现逐元素一致
  - **【构建】**`compose-minecraft` 升至 `0.2.2`（新增 BlockState 级方块渲染），并把该依赖从 `compileOnly` 改为 `compileOnlyApi`：编译期经 `apiElements` 传递给下游，运行期仍由平台提供，下游模块无需再自行声明版本

v1.1.0-alpha
  - `Minecraft`版本更新至`26.3`（Fabric API `0.165.0+26.3` / Loader `0.20.1` / Loom `1.19.3` / Fabric Kotlin `1.14.2+kotlin.2.4.21`；NeoForge `26.3.0.99` / moddev `2.0.148` / neoForm `26.3-1` / Kotlin for Forge `6.4.0`；ModMenu `21.0.0`）
  - 工具链更新至`Kotlin` `2.4.21` / `Gradle` `9.8.2`；`Mixin` `0.8.7` + MixinExtras `0.5.5`
  - **【UI】**`compose-minecraft`更新至`0.2.0`（坐标 `compose_minecraft-<platform>-26.3`），Compose 运行时随之升到 `1.12.2`
  - **【渲染】**渲染栈随 26.3 迁移到 `renderpearl`：`RenderPipeline` / `BlendFunction` / `ColorTargetState` / `PrimitiveTopology` / `GpuFormat` / `GpuTexture` / `FilterMode` 等迁到 `com.mojang.renderpearl.api.*`；自定义管线改挂 `BindGroupLayouts.PROJECTION` + `DYNAMIC_TRANSFORMS`
  - **【渲染】**`position_hsv_color.fsh` / `sokitsu_tint.fsh` 适配 26.3 着色器约束：`in` / `out` 补 `layout(location = N)`、加 `GL_ARB_separate_shader_objects`、`DynamicTransforms` UBO 字段序为 `ModelViewMat, TextureMat, ColorModulator, ModelOffset`
  - **【输入】**输入后端换成 SDL：`Keyboard` / `MouseButton` 的键码改为 `InputConstants` 的 SDL scancode 与 1 基鼠标键（左 1 / 中 2 / 右 3），新增 `KeyCode.fromKey(InputConstants.Key)` 按类型分派；`MouseCursor` 改用 `CursorTypes` + `Window.selectCursor`
  - **【输入】**键位冲突检测改为集合比较（顺序无关，非严格模式下包含关系也算冲突），并剔除 `Keyboard.UNKNOWN`：未设置的绑定之间不再误报冲突
  - **【Mixin】**`MouseHandler.onMove` 注入补 `xrel` / `yrel` 参数；`GuiRendererMixin` / `PictureInPictureRendererMixin` 的 `BlitRenderState.<init>` 目标点改用 renderpearl 的 `RenderPipeline`；`KeyboardHandlerMixin` 改用 `InputConstants.PRESS` / `RELEASE` / `REPEAT`
  - **【工程】**Gradle wrapper 升至 `9.8.2`（Loom 1.19.3 要求 ≥ 9.8.0）；`maven.forpleuvoir.moe/snapshots` 仓库加 group 过滤，避免它对 `net.fabricmc` 依赖的 502 打断解析
  - **【破坏性变更】**依赖坐标随 MC 版本变为`moe.forpleuvoir:ibukigourd-<platform>-26.3`
  - **【破坏性变更】**快捷键键码改为 SDL scancode：按名称（`key.keyboard.*`）存的旧绑定仍可读取，但错位期间落成 `key.keyboard.unknown` 的绑定会被清为"未设置"，需要重新设置

v1.0.0-alpha
  - 版本号由 `0.11.1+alpha` 升至 `1.0.0-alpha`：**UI 渲染栈整体替换**，属破坏性更新，升级前请读末尾的「破坏性变更」
  - 本条目覆盖自 `v0.11.0+alpha`（`26.1.2`）之后的全部改动，共 169 次提交
  - `Minecraft`版本更新至`26.2`（Fabric API `0.157.0+26.2` / Loader `0.19.3` / Loom `1.17.19`；NeoForge `26.2.0.59` / moddev `2.0.143`；ModMenu `20.0.1`）
  - 工具链更新至`Kotlin` `2.4.0` / `JVM` `25`；依赖库`nebula`更新至`0.4.0`
  - **【工程】**`aseprite`（`.ase` 解析）与 `reorderable`（拖拽排序，Apache-2.0）两个独立模块并入 `common` 源码：不再作为独立坐标发布、不再出现在对外 POM，也不再作为嵌套 jar 内嵌，随本库自身类一起分发
  - **【UI 重写】**渲染改用自研`compose-minecraft` `0.1.0`：内嵌 androidx Compose，绘制直连原版`GuiGraphics`；移除`Compose Multiplatform`桌面离屏渲染与`Skia` / `Material3` / `MaterialKolor` / `backdrop`依赖
  - **【UI 重写】**新增像素风组件库`ui/sokitsu`：`Button` / `ColorButton` / `FlatButton`(+`IconButton` / `TextButton`) / `Icon`+`Icons`(38 个`.aseprite`图标) / `Surface` / `Switch` / `Slider`(+`NumberSlider`) / `TextField`(+`NumberField`) / `Text` / `Divider` / `ProgressBar` / `RadioButton`(+`RadioButtonGroup`) / `Scroller`(常规 + flat 细条，`autoHide` / `autoFade`) / `TabStrip` / `TabRow` / `TableLayout`(+`LazyTableLayout`) / `AlertDialog`(+`SimpleAlertDialog`) / `FlexibleDialog` / `DropdownMenu` / `Tooltip` / `Toast` / `UiState`
  - **【UI 重写】**新增主题体系：`SokitsuTheme`入口、语义槽位`ColorScheme`+`ColorSchemeToken`与「调用点 > 组件 token 表 > 主题槽位」回退链、资源包主题 meta`SokitsuThemeMeta`、配置驱动的运行时覆盖`SokitsuThemeOverride`、`ThemeType`+`systemTheme()`系统主题探测
  - **【UI 重写】**新增`.aseprite`运行时程序化图集（`SokitsuAseLoader`→`SokitsuStitcher`→`SokitsuAtlasManager`，随资源重载刷新）；新增`aseprite`子模块（ASE 解析库，独立发布）；`reorderable`改为源码内嵌
  - **【UI 重写】**新增屏幕基座`SokitsuScreen`（`ComposeScreen`薄包装 + 主题 + 按窗口分辨率分档缩放`SokitsuScreenScale` / `SokitsuScreenDefaults`）与模组屏幕 API`ui/ModScreen.kt`（顶栏 + 页签条 + `ModScreenTab` / `ModScreenState`）
  - **【UI 重写】**新增组件：`Selector`(单/多选 + 搜索)、`ColorPicker`(HSV/RGB 逐通道条 + 数值框 + 复制粘贴 + 透明棋盘)、`KeySetter`系列、`BezierCurveEditor`+`BezierCurvePlot`、`ItemIcon`(改走原生`Modifier.minecraftItem`，不再离屏烘焙)、`SokitsuContextMenu`(文本框右键，由`SokitsuTheme`注入)
  - **【UI 重写】**新增编辑浮层骨架`ui/editdialog`：`EditDialog` / `EditDialogContent` / `EditDialogContentList`(拖拽排序) / `EditDialogContentCards` / `DragHandle` / `RemoveButton`+`RemoveConfirmButton`
  - **【UI 重写】**新增全局覆盖层`ui/overlay`：`OverlayService`(按 key 注册常驻内容 + `present`门控 + 帧回调)、`OverlayHost`(自持常驻场景，`GuiRendererOverlayMixin`每帧驱动，与屏幕同档缩放，空闲帧零开销)、`OverlayContainer`；`Toast`改为覆盖层的注册条目，`Tooltip`不再产生布局节点
  - **【UI 重写】**`SokitsuScreenRoot`缩放档改读窗口尺寸快照（`LocalWindowInfo.containerSize`）后经`LocalDensity`下发，尺寸与密度同帧生效，消除换档中间帧造成的列表视口塌陷与行内弹层被关
  - **【UI 重写】**`EditDialogContentCards`新增`title`插槽；`IconButton`内容内边距与最小尺寸改由 compositionLocal 提供并支持局部覆盖；列表与卡片关闭新条目淡入动画
  - **【UI 重写】**`SimpleAlertDialog`直通`colors` / `sprite` / `contentPadding` / `minWidth` / `maxWidth`，移除四个单槽位颜色参数；`DragHandle` / `RemoveConfirmButton`默认值改取`LocalIconScale` / `IconButtonDefaults.LocalContentPadding`，`RemoveConfirmButton`沿用缺省确认按钮
  - **【UI 重写】**`KeyedListState`的值改为每条目独立状态（变化判定由`rememberKeyedList(list, key, policy)`指定，默认`structuralEqualityPolicy`），并暴露`values`只读视图供列表容器取条目值快照
  - **【配置】**配置 GUI 重建：`ConfigManagerWrapper`(页签导航 + 跨分组搜索 + 面包屑)、`ConfigGroupWrapper`、行骨架`ConfigRowWrapper`(名称 / 控件 / 重置 / tooltip / 悬停高亮)、各类型 wrapper
  - **【配置】**新增对外扩展点：`UIWrappers`(按节点类型或值类型注册整行呈现)与单节点`uiWrapper { }`(空实现 = 该行不出行)
  - **【配置】**新增配置项构造器：`configEnum(name, default, codec)`(自定义枚举`Codec`)、`configVector2i/2f/2d`与`configVector3i/3f/3d`、`configStringPair` / `configPair` / `configPairList`、`configKeyCode`、`configKeybind` / `configToggleKeybind`
  - **【配置】**屏幕与对话框配置组重做：进出场时长 / 偏移 / 淡入淡出、停画世界、背景模糊`background_blur`+固定半径`background_blur_radius`、解除界面内 60 帧上限`unlimit_framerate`、进出场缓动`easing`与自定义曲线`easing_custom`(配曲线编辑器)、`pause_game`(作为`SokitsuScreen.pauseGame`缺省值)
  - **【配置】**主题配置组回归：`mode`(跟随系统 / 深色 / 浅色 / 自定义)+`custom_scheme`+配色方案编辑器(槽位按钮组 + 亮暗标记)
  - **【配置】**`configToggleKeybind`切换时默认弹一条「所属组 → 配置名 : 开/关」的`Toast`(tag 取配置路径，连按只刷新同一条)
  - **【配置】**列表行留白与图标倍率可配：`EditDialogContentList`新增`iconScale`（默认 2）与`rowModifier`（默认整行悬停高亮）；行高改由行内容 + `rowVerticalPadding`（默认 8dp）决定，`rowSpacing`默认 8dp；配置列表行底色改用`surfaceVariant`；`KeybindSettingSetButton`图标改用`Icons.Setting`
  - **【事件 / 输入】**键盘与鼠标事件支持取消(含按住重复一并吞掉)，新增`KeyEnvironment`(环境限定)与`KeyTriggerTiming`(按下 / 按住 / 长按 / 长按持续 / 松开 / 按下与松开)
  - **【事件 / 输入】**`Keybind` / `KeybindSetting`支持穿透、严格、环境、长按阈值与重复间隔；`InputHandler`提供冲突检测与可注销句柄；键位捕获改为事件驱动
  - **【事件 / 输入】**新增`hs:input`指令（`clear`子命令调用`InputHandler.releaseAll()`释放全部按键）；`IbukiGourdCommand`改为`Initializable`并加入客户端初始化列表
  - **【文本 / i18n】**文本 DSL 与内联样式解析、文本排版工具(`wrapToLines` / `wrapToTextLines` / 尺寸测量)、新增`ThemeLang`；语言文件键整理
  - **【工具】**新增`ColorConvert` / `ColorContrast`(颜色互转与对比色)、`util.codec`(`Codec.identifier`工厂化 + `Codec.ibukigourdIdentifier` + Compose 尺寸编解码`dp` / `size` / `dpSize` / `intSize` / `padding` / `offset`)、`util.math.easing`(`Easing` / `CubicBezier` / `EasingCurve` / `EasingPreset`)
  - **【文档】**`README`(中 / 英)重写为「特性表 + 依赖 + 三分钟上手 + 手册索引」；新增`doc/manual/`开发者手册（12 章：接入 / 配置 / 配置界面 / 指令 / 事件 / 输入 / 文本 / 屏幕与组件 / 覆盖层与提示 / 任务与工具 / 多加载器 / 常见问题）
  - **【工程】**开发期测试屏扩充到 35 个（`SokitsuTestScreen`主菜单 + `igtest`指令）
  - **【破坏性变更】**旧 UI API 全部移除：`openComposeScreen` / `openComposePopupScreen` / `IbukiGourdTheme` / 旧`ComposeScreen` / `SkiaContext` / 旧抽屉式`ModScreen`；改用`SokitsuScreen.open { }`+`SokitsuTheme`+`ui/ModScreen.kt`
  - **【破坏性变更】**`MutableText.withColor` / `withShadowColor`的 Compose 颜色重载移除；`Style.color`扩展改名`Style.nebulaColor`
  - **【破坏性变更】**Cache 配置组（旧`Skia`图集缓存）与`ConfigWrapperLang.cacheUsed` / `cacheLimit` / `cacheMb`移除
  - **【破坏性变更】**依赖坐标随 MC 版本变为`moe.forpleuvoir:ibukigourd-<platform>-26.2`；新版 Loom 无 remap 环节，Fabric 侧用普通`implementation`引入（不再有`modImplementation`）
  - **【破坏性变更】**配置项构造器是`context(ConfigGroup)`函数，调用方模块若报 context 相关编译错误需补上`-Xcontext-parameters`

v0.11.0+alpha
  - `Minecraft`版本更新至`26.1.2`
  - 集成`Compose Multiplatform`桌面渲染引擎，迁移至`Material3` + `MaterialKolor`
  - 实现基于`GuiGraphicsExtractor`的新渲染系统及`Skia`离屏物品渲染
  - 重构配置 GUI，新增`Toast`通知、`ColorPicker`、`DurationSlider`、`Selector`、`SearchPanel`等组件
  - 新增`ECS`事件通道系统
  - 重构输入系统、内联样式文本渲染与翻译系统

v0.10.4+beta
  - 修复了与Modern UI 文本渲染器不兼容的问题
  - 修复了内联样式文本解析器无法正常解析`keybindContent`的问题
  - Gui部分小幅修改,使用`Animator`代替了原来的动画计算方式

v0.10.3+beta
 - 修复布局问题
 - 部分API变动

v0.10.2+beta
 - 线性布局新增了`priority`属性, 用于设置测量的优先级
 - 修复了服务端无法加载模组的问题
 - 优化部分组件布局问题

v0.10.1+beta
- `Minecraft`版本更新至`1.21.11`
- 代码结构优化

v0.10.0+beta
 - `Minecraft`版本更新至`1.21.10`,并且支持`Neoforge`
 - 为屏幕添加了淡入动画
 - 渲染部分代码大幅修改
 - 暂时移除了屏幕模糊设置
