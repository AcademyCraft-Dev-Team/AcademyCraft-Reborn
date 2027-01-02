@file:OptIn(ExperimentalContracts::class)

package org.academy.api.client.gui.dsl

import net.minecraft.resources.ResourceLocation
import org.academy.api.client.gui.event.OnClickListener
import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.texture.IdentifierTextureSource
import org.academy.api.client.gui.texture.TextureSource
import org.academy.api.client.gui.widget.*
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.InvocationKind.EXACTLY_ONCE
import kotlin.contracts.contract

fun WidgetContainer.nextChildName(base: String): String {
    if (base !in children) return base
    var n = 1
    while ("${base}_$n" in children) n++
    return "${base}_$n"
}

fun WidgetContainer.text(
    text: String,
    name: String = nextChildName("text"),
    init: TextWidget.() -> Unit = {}
): TextWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    return add(name, TextWidget(text), init)
}

fun WidgetContainer.image(
    texture: ResourceLocation,
    name: String = nextChildName("image"),
    init: ImageWidget.() -> Unit = {}
): ImageWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    return add(name, ImageWidget(IdentifierTextureSource(texture)), init)
}

fun WidgetContainer.image(
    texture: TextureSource?,
    name: String = nextChildName("image"),
    init: ImageWidget.() -> Unit = {}
): ImageWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    return add(name, ImageWidget(texture), init)
}

fun WidgetContainer.monochromeImage(
    texture: ResourceLocation,
    name: String = nextChildName("mono_image"),
    init: MonochromeImageWidget.() -> Unit = {}
): MonochromeImageWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    return add(name, MonochromeImageWidget(texture), init)
}

fun WidgetContainer.spriteSheet(
    texture: ResourceLocation,
    orientation: Orientation,
    sheetWidth: Int,
    sheetHeight: Int,
    frameWidth: Int,
    frameHeight: Int,
    frameCount: Int,
    name: String = nextChildName("sprite_sheet"),
    init: SpriteSheetWidget.() -> Unit = {}
): SpriteSheetWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    val widget = SpriteSheetWidget(
        texture, orientation, sheetWidth, sheetHeight, frameWidth, frameHeight, frameCount
    )
    return add(name, widget, init)
}

fun WidgetContainer.fill(
    color: Int,
    name: String = nextChildName("fill"),
    init: FillWidget.() -> Unit = {}
): FillWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    return add(name, FillWidget(color), init)
}

fun WidgetContainer.empty(
    name: String = nextChildName("empty"),
    init: EmptyWidget.() -> Unit = {}
): EmptyWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    return add(name, EmptyWidget(), init)
}

fun WidgetContainer.blurPanel(
    radius: Float = 8f,
    name: String = nextChildName("blur_panel"),
    init: BlurPanelWidget.() -> Unit = {}
): BlurPanelWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    return add(name, BlurPanelWidget(radius), init)
}

fun WidgetContainer.roundedRect(
    fillColor: Int = 0xFFFFFFFF.toInt(),
    radius: Float = 4f,
    name: String = nextChildName("rounded_rect"),
    init: RoundedRectWidget.() -> Unit = {}
): RoundedRectWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    return add(name, RoundedRectWidget(fillColor, radius), init)
}

fun WidgetContainer.nineSlice(
    texture: ResourceLocation,
    left: Float = 0f,
    right: Float = 0f,
    top: Float = 0f,
    bottom: Float = 0f,
    name: String = nextChildName("nine_slice"),
    init: NineSliceWidget.() -> Unit = {}
): NineSliceWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    return add(name, NineSliceWidget(texture, left, right, top, bottom), init)
}

fun WidgetContainer.blendQuad(
    name: String = nextChildName("blend_quad"),
    init: BlendQuadWidget.() -> Unit = {}
): BlendQuadWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    return add(name, BlendQuadWidget(), init)
}

fun WidgetContainer.button(name: String = nextChildName("button"), init: ButtonWidget.() -> Unit = {}): ButtonWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    return add(name, ButtonWidget(), init)
}

fun WidgetContainer.toggle(
    checked: Boolean = false,
    name: String = nextChildName("toggle"),
    init: ToggleButtonWidget.() -> Unit = {}
): ToggleButtonWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    val widget = ToggleButtonWidget()
    widget.isChecked = checked
    return add(name, widget, init)
}

fun WidgetContainer.radio(
    name: String = nextChildName("radio"),
    init: RadioButtonWidget.() -> Unit = {}
): RadioButtonWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    return add(name, RadioButtonWidget(), init)
}

fun WidgetContainer.progress(
    name: String = nextChildName("progress"),
    init: ProgressBarWidget.() -> Unit = {}
): ProgressBarWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    return add(name, ProgressBarWidget(), init)
}

fun WidgetContainer.textBox(
    maxLength: Int = 32,
    name: String = nextChildName("text_box"),
    init: TextInputWidget.() -> Unit = {}
): TextInputWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    return add(name, TextInputWidget(maxLength), init)
}

fun WidgetContainer.seekBar(
    name: String = nextChildName("seek_bar"),
    init: SeekBarWidget.() -> Unit = {}
): SeekBarWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    return add(name, SeekBarWidget(), init)
}

fun standaloneColumn(spacing: Float = 0f, init: LinearLayoutWidget.() -> Unit = {}): LinearLayoutWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    val widget = LinearLayoutWidget()
    widget.orientation = Orientation.VERTICAL
    widget.spacing = spacing
    widget.layoutParams = LinearLayoutWidget.LayoutParams()
    return widget.apply(init)
}

fun standaloneRow(spacing: Float = 0f, init: LinearLayoutWidget.() -> Unit = {}): LinearLayoutWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    val widget = LinearLayoutWidget()
    widget.orientation = Orientation.HORIZONTAL
    widget.spacing = spacing
    widget.layoutParams = LinearLayoutWidget.LayoutParams()
    return widget.apply(init)
}

fun standaloneFrame(init: FrameLayoutWidget.() -> Unit = {}): FrameLayoutWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    val widget = FrameLayoutWidget()
    widget.layoutParams = FrameLayoutWidget.LayoutParams()
    return widget.apply(init)
}

fun WidgetContainer.column(
    name: String = nextChildName("column"),
    spacing: Float = 0f,
    init: LinearLayoutWidget.() -> Unit = {}
): LinearLayoutWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    val widget = LinearLayoutWidget()
    widget.orientation = Orientation.VERTICAL
    widget.spacing = spacing
    return add(name, widget, init)
}

fun WidgetContainer.row(
    name: String = nextChildName("row"),
    spacing: Float = 0f,
    init: LinearLayoutWidget.() -> Unit = {}
): LinearLayoutWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    val widget = LinearLayoutWidget()
    widget.orientation = Orientation.HORIZONTAL
    widget.spacing = spacing
    return add(name, widget, init)
}

fun WidgetContainer.anchor(
    name: String = nextChildName("anchor"),
    init: AnchorLayoutWidget.() -> Unit = {}
): AnchorLayoutWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    return add(name, AnchorLayoutWidget(), init)
}

fun WidgetContainer.frame(
    name: String = nextChildName("frame"),
    init: FrameLayoutWidget.() -> Unit = {}
): FrameLayoutWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    return add(name, FrameLayoutWidget(), init)
}

fun WidgetContainer.grid(
    columns: Int,
    name: String = nextChildName("grid"),
    rows: Int = 0,
    init: GridLayoutWidget.() -> Unit = {}
): GridLayoutWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    val widget = GridLayoutWidget()
    widget.columns = columns
    widget.rows = rows
    return add(name, widget, init)
}

fun WidgetContainer.wrap(
    name: String = nextChildName("wrap"),
    init: WrapLayoutWidget.() -> Unit = {}
): WrapLayoutWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    return add(name, WrapLayoutWidget(), init)
}

fun WidgetContainer.dock(
    name: String = nextChildName("dock"),
    init: DockLayoutWidget.() -> Unit = {}
): DockLayoutWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    return add(name, DockLayoutWidget(), init)
}

fun WidgetContainer.stack(
    name: String = nextChildName("stack"),
    init: StackLayoutWidget.() -> Unit = {}
): StackLayoutWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    return add(name, StackLayoutWidget(), init)
}

fun WidgetContainer.aspect(
    ratio: Float,
    name: String = nextChildName("aspect"),
    init: AspectLayoutWidget.() -> Unit = {}
): AspectLayoutWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    return add(name, AspectLayoutWidget(ratio), init)
}

fun WidgetContainer.scrollPanel(
    orientation: Orientation? = Orientation.VERTICAL,
    name: String = nextChildName("scroll"),
    content: Widget? = null,
    init: ScrollPanelWidget.() -> Unit = {}
): ScrollPanelWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    val widget = ScrollPanelWidget(orientation)
    addChild(name, widget)
    if (content != null) widget.setContent(content)
    return widget.apply(init)
}

fun ScrollPanelWidget.linearContent(
    name: String = nextChildName("content"),
    spacing: Float = 0f,
    init: LinearLayoutWidget.() -> Unit = {}
): LinearLayoutWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    val list = if (getPanelOrientation() == Orientation.HORIZONTAL) {
        row(name, spacing) { lp { wrapContent().matchHeight() } }
    } else {
        column(name, spacing) { lp { wrapContent().matchWidth() } }
    }
    return list.apply(init)
}

fun WidgetContainer.scrollBar(
    panel: ScrollPanelWidget,
    orientation: Orientation = Orientation.VERTICAL,
    name: String = nextChildName("scroll_bar"),
    init: ScrollBarWidget.() -> Unit = {}
): ScrollBarWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    return add(name, ScrollBarWidget(panel, orientation), init)
}

fun WidgetContainer.radioGroup(
    name: String = nextChildName("radio_group"),
    init: RadioGroupWidget.() -> Unit = {}
): RadioGroupWidget {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    return add(name, RadioGroupWidget(), init)
}

fun <T : Widget> WidgetContainer.add(widget: T, init: T.() -> Unit = {}): T {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    return add(nextChildName("widget"), widget, init)
}

fun <T : Widget> WidgetContainer.add(
    name: String,
    widget: T,
    init: T.() -> Unit = {}
): T {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    addChild(name, widget)
    return widget.apply(init)
}

fun <T : Widget> WidgetContainer.replace(
    name: String,
    widget: T,
    init: T.() -> Unit = {}
): T {
    contract { callsInPlace(init, EXACTLY_ONCE) }
    replaceChild(name, widget)
    return widget.apply(init)
}

fun ButtonWidget.onClick(handler: () -> Unit): ButtonWidget {
    onClickListener = OnClickListener { handler() }
    return this
}

fun BlurPanelWidget.onClick(handler: () -> Unit): BlurPanelWidget {
    onClick = handler
    return this
}

fun ToggleButtonWidget.onCheckedChange(handler: (Boolean) -> Unit): ToggleButtonWidget {
    onCheckedChangeListener =
        object : ToggleButtonWidget.OnCheckedChangeListener {
            override fun onCheckedChanged(toggle: ToggleButtonWidget, isChecked: Boolean) {
                handler(isChecked)
            }
        }
    return this
}
