# 组件复用与自定义控件

## 先从容器扩展函数开始

只需要组合现有控件时，给 `WidgetContainer` 写一个扩展函数。需要指定父容器类型时收窄接收者。固定的内容直接写在函数里，变化的部分用数据、事件回调或带接收者的函数传入。

```kotlin
private fun WidgetContainer.section(
    name: String,
    title: String,
    body: LinearLayoutWidget.() -> Unit
) = column(name, spacing = 2f) {
    text(title, "title") { lp(height = 12f) }
    body()
}
```

```kotlin
section("page_settings", "Settings") {
    toggle(checked = enabled) {
        lp(16f, 9f)
        onCheckedChange { enabled = it }
    }
}
```

这里的 `body()` 在已有列中执行，没有额外的包装节点。调用者可以继续用所有列内构建函数。要在外层操作这个分区，直接接收
`section` 的返回值。

## 需要自定义绘制、测量或输入时再写控件

- 通用控件放在 `org.academy.api.client.gui.widget`，如 `ImageWidget`、`ProgressBarWidget`。
- 单个界面专用的控件放在该界面类中，用 `private class`，需要访问界面状态时用 `private inner class`。不要另建
  `org.academy.internal.client.gui.widget`。
- 使用 `add(widget)` 或 `add(name, widget)` 加入当前容器。返回值与初始化块都保留具体类型，无需强转。需要创建多份时分别构造实例，同一个控件只能有一个父容器。

```kotlin
val preview = add(PreviewWidget()) {
    lp(64f, 48f, Gravity.CENTER)
}
```

已有结构只需要改颜色、文字或尺寸时使用[样式](declarations.md)。自定义控件内部的资源申请与释放继续遵循宿主的挂载和卸载流程。
