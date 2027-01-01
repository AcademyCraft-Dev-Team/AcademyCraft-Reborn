# GUI 宿主接入与资源管理

控件构建和排版见 [GUI 编写规范](grammar/README.md)。游戏负责确定每帧可见的 Screen 和 HUD，桌面编辑器负责窗口、呈现与后端。控件树由所属宿主管理。

## HUD

实现 [HudLayer](../../mod/src/main/kotlin/org/academy/api/client/hud/HudLayer.kt)
，提供唯一且稳定的标识和专属根控件。挂载期间保持根对象不变，重排时更新它的子级。

```kotlin
object Notice : HudLayer {
    private val tree = FrameLayoutWidget().apply {
        addChild("notice", TextWidget("Ready"))
    }

    override fun id() = "example.notice"
    override fun root() = tree
}
```

在客户端初始化时调用 `HudLayers.register(Notice)`，卸载时调用 `HudLayers.unregister(Notice)`
。同一对象在同一位置重复注册无效果。更换位置前先注销。插件自行撤销外部事件订阅。

| 位置                        | 合成时机与限制                                                                                                                    |
|-----------------------------|-----------------------------------------------------------------------------------------------------------------------------------|
| `HudPlacement.BEFORE_GUI`   | 默认位置，绘制到原版 GUI 之前。需要直接使用主目标的 `AddonHudOverlay` 只能使用这个位置                                            |
| `HudPlacement.AFTER_HOTBAR` | 通过 `HudLayers.register(Notice, HudPlacement.AFTER_HOTBAR)` 注册。原版在快捷栏后采样独立的预乘 RGBA 输出，无法从该输出模糊快捷栏 |

[HudLayerHost](../../mod/src/main/kotlin/org/academy/internal/client/hud/HudLayerHost.kt) 在同步名单后挂载根，首次可见时创建上下文。HUD
的显示决定使用原版提取后的本帧状态。隐藏时仍可执行状态更新。移除时先卸载根、关闭上下文，再调用 `onRemoved`
。示例见[受控目标 HUD](../../addon/src/main/kotlin/org/academy/addon/client/hud/ability/ControlledTargetsHud.kt)。

## Screen

自有 Screen 基类可实现 [ScreenUiHost](../../mod/src/main/kotlin/org/academy/api/client/gui/screen/ScreenUi.kt)。每个页面持有独立的
`override val screenUi = ScreenUi()`
。参考[附属界面示例](../../addon/src/main/kotlin/org/academy/addon/client/gui/screen/AddonScreenSmoke.kt)。

1. 在 `init` 中用 `screenUi.rebuild { … }` 构建内容。重建会取消指针捕获、卸载旧树并更新代次。
2. 在 `extractRenderState` 中按叠放顺序调用 `extractUiLayer(graphics)`。返回值表示是否登记了本层采样。未引用的录制会被丢弃。
3. 将输入事件交给 `screenUi`，未消费时继续原版分发。容器页面还要区分物品槽和控件各自接收的按下事件。
4. 在 `removed` 中调用 `screenUi.detach()`。

直接实现 [RenderRoot](../../mod/src/main/kotlin/org/academy/api/client/gui/screen/RenderRoot.kt) 时，以 Screen
本身作为图层身份。可重建的根需提供递增代次。[ScreenFrames](../../mod/src/main/kotlin/org/academy/api/client/gui/screen/ScreenFrames.kt)
在上传后保留绘制包，直到原版采样前再次核对挂载、上下文和代次。失效时清空该层独立输出，保留共享主目标的其他内容。

## 设备与缓存

- [UiDeviceResources](../../mod/src/main/kotlin/org/academy/api/client/gui/environment/UiDeviceResources.kt)
  在设备存活期间绑定一个环境。关闭上下文、动态纹理、图集与字体资源后才恢复原环境。桌面窗口和后端由 [DesktopApplication](../../editor/src/main/kotlin/org/academy/desktop/platform/DesktopApplication.kt)
  管理。
- `UiEnvironment.itemRenderer` 是可选能力。只有游戏适配器读取世界、玩家和原版物品模型。使用 `ItemStackDrawCommand.extract`
  提取图标，缺少能力或模型时保留其余绘制命令。
- 录制、批次规划和几何缓存分别判断能否复用。即使复用计划，也要检查字形就绪状态、动态纹理和当帧物品视图。仍在使用的纹理和缓冲区等待设备完成信号后释放。

在仓库根目录按需运行 `./dev smoke screen hud inventory addon`。桌面宿主使用 `./dev smoke empty slider failure`
。静音和日志检查见[本地验证](../README.md#自动化客户端必须静音)。
