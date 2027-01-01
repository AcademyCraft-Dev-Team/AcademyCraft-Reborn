# 界面树与作用域

## 选择入口

| 所在位置                   | 建树方式                                               |
|----------------------------|--------------------------------------------------------|
| 普通 `UiScreen.onInit`     | 在 `root.apply { ... }` 内构建                         |
| `ContainerUiScreen.onInit` | 在传入的 `pageInv`、`content` 等容器内构建             |
| 已有容器                   | 直接调用构建函数，或把一组子节点提成容器扩展函数       |
| 需要返回未挂载的根         | `standaloneFrame`、`standaloneRow`、`standaloneColumn` |

屏幕基类在 `screenUi.rebuild` 中负责清空、挂载和失败清理。子类只添加自己的内容。独立根在显式加入容器前保持独立，哪怕它是在另一棵树的构建块里创建的。

## 让缩进反映树的结构

```kotlin
override fun onInit() {
    root.apply {
        frame("panel") {
            lp(176f, 187f, Gravity.CENTER)
            text(title.string, "title") {
                lp { wrapContent().margin(8f) }
                textSize = 8f
            }
        }
    }
}
```

`frame`、`row`、`button`、`text`、`add` 等在当前容器里创建或加入一个节点。`if`、`for`、`apply`
和普通函数调用本身不加节点。嵌套时默认使用最近的适用接收者。需要操作外层时保存引用或显式使用 `this@row`
等标签，尤其注意叶子控件内部调用容器函数会找到外层容器。

布局通常靠前写，属性、监听器和子节点按依赖关系排列。需要先创建文字再绑定按钮时，可把 `button.onClick { ... }`
放在两者创建之后。空行用于区分声明、内容、动画等逻辑组，连续的短控件可以相邻。

## 名称与引用

- 优先用构建函数的返回值。需要按名查找、替换、定位或调试时提供稳定名称。
- 页面代码沿用主体在前的命名，如 `page_settings`、`button_back`、`pageSettings`、`buttonBack`。类名沿用 Kotlin 习惯，如
  `TerminalHud`。
- 默认名在同一个父容器内避开已用名称，如 `text`、`text_1`。`add(widget)` 使用 `widget`、`widget_1`。动态列表要稳定识别同一项时使用业务标识。
- 同名加入会影响原节点。需要替换时明确写 `replace(name, widget)`。调整布局时保留原有查找键与绘制顺序。

## 滚动列表

```kotlin
row("body", spacing = 2f) {
    lp(height = 60f)
    val panel = scrollPanel(name = "entries") {
        lp(width = 0f, weight = 1f) { matchHeight() }
        linearContent(spacing = 2f) {
            entries.forEach { entry ->
                text(entry) { lp(height = 12f) }
            }
        }
    }
    scrollBar(panel) { lp(width = 4f) { matchHeight() } }
}
```

`linearContent` 返回列表容器，默认名为 `content`。竖向滚动使用等宽、按内容测高的列，横向滚动使用等高、按内容测宽的行。未指定方向时与滚轮一样按竖向处理。可以在块中用
`lp` 覆盖尺寸。滚动面板只容纳一个直接子节点。自由排版可直接加入 `frame`、网格或预先建好的 `content`。

## 挂载和更新

[构建函数](../../../mod/src/main/kotlin/org/academy/api/client/gui/dsl/WidgetsDsl.kt)
先把控件加入父容器，再在控件上执行初始化块。此时父容器、名称和布局参数已经确定。需要在加入前设置的属性先写进
`widget.apply { ... }`，这时要自行考虑未挂载的默认尺寸。单选按钮加入组后可直接 `selectButton(button)`。

运行时改已有属性或用 `widget.lp(...)` 更新布局。动态列表只清空自己的内容容器，重建后重新绑定引用。不要在逐帧回调里重建整棵树。
