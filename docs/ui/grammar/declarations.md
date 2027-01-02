# 变量、跨层引用和样式

## 控件引用放在使用它的作用域

同层直接接收构建函数的返回值。跨层时，把类型明确的 `val` 放在需要它的最近一层，在必经的构建块中赋值一次。

```kotlin
val labelStatus: TextWidget
val panel = standaloneColumn(spacing = 2f) {
    row("row_status") {
        lp(height = 16f)
        labelStatus = text("", "label_status") { lp(gravity = Gravity.CENTER_VERTICAL) }
    }
    button("clear") {
        lp(height = 16f)
        onClick { labelStatus.text = "" }
        text("Clear") { gravity = Gravity.CENTER }
    }
}
labelStatus.text = status
```

框架的控件构建函数向 Kotlin 编译器声明初始化块在正常返回前执行一次。漏赋值或多次赋值会在编译时暴露。这个保证不延伸到点击回调、可能为空的循环或任意自定义函数。分支可以直接用
`if` 或 `when` 返回控件。多项引用用集合保存。需要重建的页面字段按实际生命周期重新绑定，确实延后初始化的字段仍可用
`lateinit var`。

前面的按钮依赖后面创建的标签时，可以先建好两者，再用 `button.onClick { label.text = next() }` 连接交互。这样也能保留绘制顺序。

## 样式复用属性，组件复用结构

`WidgetStyle<T>` 是 `T.() -> Unit` 的别名。它可以直接作为构建函数的 `init`，也可以在控件块里调用。`then` 先执行原样式再执行追加的配置。

```kotlin
val caption: WidgetStyle<TextWidget> = {
    lp(height = 12f)
    textSize = 8f
    gravity = Gravity.CENTER_LEFT
}
val hint = caption.then { alpha = 0.65f }

column {
    text("Title", init = caption)
    text("Description", "hint", hint)
    text("Status") {
        hint()
        lp(height = 14f)
        alpha = 1f
    }
}
```

每次调用都作用在当前控件上。样式里写共享的外观与布局，单个控件的事件和动态状态留在调用处。重复出现的整组子节点提成[容器扩展函数](widget.md)。

## 常量就近声明

只在当前构建中使用的数值用局部 `val`，例如 `val finalHeight = 187f`。数量较多或跨界面复用时，先检查 `R.ui` 里已有的分区，如
`R.ui.terminal_hud`、`R.ui.wireless_panel`。新增分区按界面命名，分区和常量用小写加下划线，如
`R.ui.container_ui.final_height`。附加模组专用常量按同样方式放在 `AddonResources.ui`。
