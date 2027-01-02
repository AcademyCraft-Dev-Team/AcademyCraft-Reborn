# GUI 编写规范

主模组和附加模组的界面、终端应用、HUD 共用 `org.academy.api.client.gui.dsl.*`。从宿主给出的容器开始，直接写控件树。原版控件、直接绘制和布局引擎沿用各自的生命周期。

## 从一个面板开始

```kotlin
import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.layout.Gravity

fun counterPanel() = standaloneFrame {
    column("panel", spacing = 4f) {
        lp(120f, 64f, Gravity.CENTER) { padding(4f) }

        var count = 0
        val label = text("0") { lp(height = 12f) }
        button("increment") {
            lp(height = 16f)
            onClick { label.text = (++count).toString() }
            text("+") { gravity = Gravity.CENTER }
        }
    }
}
```

这个函数返回尚未挂载的根。已有容器可以直接写 `column { ... }`，也可以用 `add("counter", counterPanel())`
插入整棵子树。示例中的列让子项自动占满宽度，按钮让文字占满可用区域。点击只改文字，保留原有控件。

## 按需选写法

| 想做的事                     | 写法                                                                                          |
|------------------------------|-----------------------------------------------------------------------------------------------|
| 按父容器默认规则排版         | `text(title)`，无需空块和占位名称                                                             |
| 定高、指定宽高、分配剩余空间 | `lp(height = 12f)`、`lp(16f, 16f)`、`lp(width = 0f, weight = 1f)`                             |
| 在框内定位                   | `lp(80f, 20f, Gravity.CENTER)` 或 `lp { at(8, 6, 80, 20) }`                                   |
| 组合复杂布局                 | `lp(height = 12f) { marginHorizontal(4f) }` 或直接写 `lp { ... }`                             |
| 复用一组属性                 | `val title: WidgetStyle<TextWidget> = { textSize = 10f }`，使用 `text("Title", init = title)` |
| 取嵌套的控件                 | 先声明 `val label: TextWidget`，在必经的构建块中赋值一次                                      |
| 加入自定义控件               | `add(widget) { ... }` 或 `add("name", widget) { ... }`                                        |
| 构建可滚动列表               | `scrollPanel { linearContent(spacing = 2f) { ... } }`                                         |

布局、属性、事件和子节点按阅读顺序组织。常规先放布局，相关配置可紧挨着写。短块可以单行，空行用来区分不同职责。可以用 Kotlin
的条件、循环、局部变量和容器扩展函数拆分界面。保留事件、测试和调试工具依赖的名字与子节点顺序。

## 细则与实际页面

- [建树、命名和滚动](tree_structure.md) · [背包与页签](../../../mod/src/main/kotlin/org/academy/api/client/gui/screen/ContainerUiScreen.kt) · [终端应用列表](../../../mod/src/main/kotlin/org/academy/api/client/hud/terminal/TerminalHud.kt)
- [尺寸、定位和动态布局](layout_params.md) · [程序编辑器](../../../mod/src/main/kotlin/org/academy/api/client/gui/layout/ProgramEditorLayout.kt)
- [变量、跨层引用和样式](declarations.md) · [技能设置](../../../mod/src/main/kotlin/org/academy/internal/client/app/settings/ui/SkillSettingsApp.kt)
- [组件复用与自定义控件](widget.md) · [暗物质面板](../../../addon/src/main/kotlin/org/academy/addon/client/gui/screen/DarkmatterUi.kt)

## 验证

用
`./dev test mod 'org.academy.api.client.gui.*' 'org.academy.internal.client.gui.*' 'org.academy.internal.client.app.*'`
验证主模组，用 `./dev test addon` 验证附加模组。按影响范围选用 `./dev smoke terminal inventory hud addon`
。终端场景在采样结束后检查技能设置页，附加模组场景会在两种窗口尺寸下检查暗物质界面。静音和报告路径见[本地验证](../../README.md#本地验证)。
