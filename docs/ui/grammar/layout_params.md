# 尺寸与定位

## 先看父容器给出的默认值

以下是尚未自行设置布局参数的子项加入父容器时得到的模式。

| 父容器            | 默认宽度 | 默认高度 |
|-------------------|----------|----------|
| `frame`、`button` | 填满     | 填满     |
| `row`             | 按内容   | 按内容   |
| `column`          | 填满     | 按内容   |

沿用默认布局就省略 `lp`。例如列中的标题只要 `lp(height = 12f)`。先单独创建并配置过布局的控件会带着原参数入树。移入新容器时检查两个方向的尺寸。

## 简写和完整写法可以组合

```kotlin
row("actions", spacing = 4f) {
    lp(height = 16f) { marginHorizontal(4f) }

    text("Status") {
        lp(width = 0f, gravity = Gravity.CENTER_VERTICAL, weight = 1f)
    }
    button("close") {
        lp(16f, 16f)
        text("×") { gravity = Gravity.CENTER }
    }
}
```

- `lp(width, height, gravity, weight)` 的四项都可省略。传入宽或高只把对应轴设为固定尺寸，包括 `0f`。从零开始分配剩余空间时，行内用
  `width = 0f`，列内用 `height = 0f`，再指定权重。
- 块在参数之后执行，同一个字段以后写的为准。多个设置放进同一次 `lp`，可直接调用 `size`、`margin`、`padding`、`anchors`、
  `offset`，也可以链式书写。
- `matchWidth()`、`matchHeight()` 只改一个轴。`matchParent()`、`wrapContent()` 同时改两个轴。每个方向也可以用 `widthMode`、
  `heightMode` 单独指定。百分比在 `lp` 内写 `widthPercent(50f)` 表示 50%。
- `lp(gravity = Gravity.CENTER)` 控制控件在父容器中的位置。`TextWidget` 的 `gravity = Gravity.CENTER` 控制字形在控件内的位置。
- 已有的 `size(16f, 16f)` 等控件扩展仍可单独使用。多项配置优先合并到 `lp`，避免反复请求布局。不要直接改
  `widget.layoutParams`。

## 自由定位

在框内按设计坐标放置控件时可写 `lp { at(x, y, width, height) }`。四个参数同为 `Int` 或同为 `Float`
。它会设定固定尺寸和左上对齐，把左、上外边距设为坐标，清零右、下外边距。坐标相对于父容器内边距以内的区域。行、列仍然按顺序排布子项。

```kotlin
frame("preview") {
    lp(140f, 60f, Gravity.CENTER)
    fill(0x66FFFFFF, "rule") { lp { at(8, 24, 124, 1) } }
    text("Preview") { lp { at(8f, 5.5f, 100f, 12f) } }
}
```

## 运行时更新

```kotlin
label.lp(height = nextHeight) { marginTop(gap) }
```

[`lp`](../../../mod/src/main/kotlin/org/academy/api/client/gui/dsl/UiDsl.kt)
返回原控件并保留具体类型。首次配置会创建独立参数。已有参数时保留父容器的参数类型，只在通用布局字段发生变化时请求重新布局。未传的字段沿用当前值，重新调用不会自动还原默认值。
