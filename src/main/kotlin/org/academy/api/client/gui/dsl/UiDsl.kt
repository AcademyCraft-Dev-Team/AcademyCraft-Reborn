package org.academy.api.client.gui.dsl

import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.widget.Widget
import org.academy.api.client.gui.widget.WidgetContainer

typealias WidgetStyle<T> = T.() -> Unit

fun <T : Widget> WidgetStyle<T>.then(next: WidgetStyle<T>): WidgetStyle<T> = {
    this@then(this)
    next()
}

fun <T : Widget> T.lp(
    width: Float? = null,
    height: Float? = null,
    gravity: Int? = null,
    weight: Float? = null,
    init: WidgetContainer.LayoutParams.() -> Unit = {}
): T = lp {
    if (width != null) this.width(width)
    if (height != null) this.height(height)
    if (gravity != null) this.gravity(gravity)
    if (weight != null) this.weight(weight)
    init()
}

fun <T : Widget> T.lp(init: WidgetContainer.LayoutParams.() -> Unit): T {
    val current = layoutParams
    if (current === WidgetContainer.LayoutParams.NONE) {
        layoutParams = WidgetContainer.LayoutParams().apply(init)
    } else {
        val before = WidgetContainer.LayoutParams(current)
        current.init()
        if (!current.sameLayout(before)) requestLayout()
    }
    return this
}

fun WidgetContainer.LayoutParams.matchWidth() = widthMode(SizeMode.MATCH_PARENT)

fun WidgetContainer.LayoutParams.matchHeight() = heightMode(SizeMode.MATCH_PARENT)

fun WidgetContainer.LayoutParams.wrapContent() = sizeMode(SizeMode.WRAP_CONTENT)

fun WidgetContainer.LayoutParams.at(x: Int, y: Int, width: Int, height: Int) =
    at(x.toFloat(), y.toFloat(), width.toFloat(), height.toFloat())

fun WidgetContainer.LayoutParams.at(x: Float, y: Float, width: Float, height: Float) =
    size(width, height).gravity(Gravity.TOP_LEFT).margin(x, y, 0f, 0f)

fun Widget.size(width: Float, height: Float): Widget = lp { size(width, height) }

fun Widget.width(width: Float): Widget = lp { width(width) }

fun Widget.height(height: Float): Widget = lp { height(height) }

fun Widget.widthMode(widthMode: SizeMode): Widget = lp { widthMode(widthMode) }

fun Widget.heightMode(heightMode: SizeMode): Widget = lp { heightMode(heightMode) }

fun Widget.sizeMode(sizeMode: SizeMode): Widget = lp { sizeMode(sizeMode) }

fun Widget.sizeMode(widthMode: SizeMode, heightMode: SizeMode): Widget = lp { sizeMode(widthMode, heightMode) }

fun Widget.matchWidth(): Widget = lp { matchWidth() }

fun Widget.matchHeight(): Widget = lp { matchHeight() }

fun Widget.matchParent(): Widget = lp { matchParent() }

fun Widget.weight(weight: Float): Widget = lp { weight(weight) }

fun Widget.gravity(gravity: Int): Widget = lp { gravity(gravity) }

fun Widget.margin(all: Float): Widget = lp { margin(all) }

fun Widget.margin(horizontal: Float, vertical: Float): Widget = lp { margin(horizontal, vertical) }

fun Widget.margin(left: Float, top: Float, right: Float, bottom: Float): Widget =
    lp { margin(left, top, right, bottom) }

fun Widget.padding(all: Float): Widget = lp { padding(all) }

fun Widget.padding(horizontal: Float, vertical: Float): Widget = lp { padding(horizontal, vertical) }

fun Widget.padding(left: Float, top: Float, right: Float, bottom: Float): Widget =
    lp { padding(left, top, right, bottom) }

fun Widget.marginLeft(left: Float): Widget = lp { marginLeft(left) }

fun Widget.marginTop(top: Float): Widget = lp { marginTop(top) }

fun Widget.marginRight(right: Float): Widget = lp { marginRight(right) }

fun Widget.marginBottom(bottom: Float): Widget = lp { marginBottom(bottom) }

fun Widget.marginHorizontal(horizontal: Float): Widget = lp { marginHorizontal(horizontal) }

fun Widget.marginVertical(vertical: Float): Widget = lp { marginVertical(vertical) }

fun Widget.paddingLeft(left: Float): Widget = lp { paddingLeft(left) }

fun Widget.paddingTop(top: Float): Widget = lp { paddingTop(top) }

fun Widget.paddingRight(right: Float): Widget = lp { paddingRight(right) }

fun Widget.paddingBottom(bottom: Float): Widget = lp { paddingBottom(bottom) }

fun Widget.paddingHorizontal(horizontal: Float): Widget = lp { paddingHorizontal(horizontal) }

fun Widget.paddingVertical(vertical: Float): Widget = lp { paddingVertical(vertical) }

fun Widget.anchors(h: Float, v: Float): Widget = lp { anchors(h, v) }

fun Widget.anchors2(h: Float, v: Float): Widget = lp { anchors2(h, v) }

fun Widget.offset(x: Float, y: Float): Widget = lp { offset(x, y) }

fun Widget.stretch(h: Boolean, v: Boolean): Widget = lp { stretch(h, v) }

fun Widget.widthPercent(p: Float): Widget {
    lp {
        widthMode = SizeMode.PERCENT
        widthPercent = p
    }
    return this
}

fun Widget.heightPercent(p: Float): Widget {
    lp {
        heightMode = SizeMode.PERCENT
        heightPercent = p
    }
    return this
}
