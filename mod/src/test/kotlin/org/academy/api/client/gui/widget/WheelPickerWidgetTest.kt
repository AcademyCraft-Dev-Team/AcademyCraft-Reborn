package org.academy.api.client.gui.widget

import com.mojang.blaze3d.platform.InputConstants
import org.academy.api.client.gui.event.MouseEvent
import org.academy.api.client.gui.frame.UiClock
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.MeasureSpec
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.render.layoutIfDirty
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WheelPickerWidgetTest {
    @Test
    fun relayoutDoesNotCancelQueuedCyclicSelection() {
        val picker = WheelPickerWidget().apply {
            setCyclic(true)
            setItemHeight(15f)
            repeat(4) { index -> addChild("item_$index", FrameLayoutWidget()) }
        }

        picker.scrollByItems(1)
        picker.scrollByItems(1)
        assertEquals(2, picker.targetSelectedPosition)
        assertEquals(0, picker.selectedPosition)

        picker.measure(
            MeasureSpec(MeasureSpec.Mode.EXACTLY, 104f),
            MeasureSpec(MeasureSpec.Mode.EXACTLY, 105f)
        )
        picker.layout(0f, 0f, 104f, 105f)

        assertEquals(2, picker.targetSelectedPosition)
        assertEquals(0, picker.selectedPosition)
    }

    @Test
    fun itemScalesAroundContainerCenterSoDriftIsWidthIndependent() {
        val picker = ProbePicker().apply {
            setItemHeight(15f)
            measure(
                MeasureSpec(MeasureSpec.Mode.EXACTLY, 120f),
                MeasureSpec(MeasureSpec.Mode.EXACTLY, 45f)
            )
            layout(0f, 0f, 120f, 45f)
        }
        val child = FrameLayoutWidget()
        child.layoutParams = WidgetContainer.LayoutParams()

        child.layoutParams.gravity = Gravity.TOP_LEFT
        assertEquals(0f, picker.alignXFor(child, 80f))

        child.layoutParams.gravity = Gravity.TOP or Gravity.RIGHT
        assertEquals(40f, picker.alignXFor(child, 80f))

        child.layoutParams.gravity = Gravity.CENTER
        assertEquals(20f, picker.alignXFor(child, 80f))

        child.layoutParams.gravity = Gravity.NO_GRAVITY
        picker.itemAlign = WheelPickerWidget.ItemAlign.RIGHT
        assertEquals(40f, picker.alignXFor(child, 80f))

        assertEquals(60f, picker.pivotXFor())
    }

    @Test
    fun wheelAnimationAdvancesOncePerFrameInsteadOfPerRender() {
        UiFrame.clear()
        val root = FrameLayoutWidget()
        val picker = WheelPickerWidget().apply {
            width = 100f
            height = 100f
            setItemHeight(10f)
            addChild("first", FrameLayoutWidget().apply { width = 10f; height = 10f })
            addChild("second", FrameLayoutWidget().apply { width = 10f; height = 10f })
        }
        root.addChild("picker", picker)
        root.layoutIfDirty(100f, 100f)
        root.dispatchAttached()
        try {
            UiClock.at(0L) { UiFrame.onFrame() }
            picker.scrollByItems(1)
            UiClock.at(100_000_000L) { UiFrame.onFrame() }
            val afterUpdate = picker.scrollOffset
            assertTrue(afterUpdate < 0f)
            Canvas().also(root::render)
            Canvas().also(root::render)
            assertEquals(afterUpdate, picker.scrollOffset)

            UiClock.at(1_000_000_000L) { UiFrame.onFrame() }
            assertEquals(0f, picker.scrollOffset, 1e-3f)
            assertEquals(1, picker.selectedPosition)
        } finally {
            root.dispatchDetached()
            UiFrame.clear()
        }
    }

    @Test
    fun cancellingDragRestoresCommittedSelectionAndStopsMotion() {
        val root = FrameLayoutWidget()
        val picker = WheelPickerWidget().apply {
            width = 100f
            height = 100f
            setItemHeight(20f)
            repeat(5) { addChild("item_$it", FrameLayoutWidget()) }
        }
        val states = mutableListOf<Int>()
        val offsets = mutableListOf<Float>()
        val selections = mutableListOf<Int>()
        picker.setOnWheelScrollListener(object : WheelPickerWidget.OnWheelScrollListener {
            override fun onWheelScrolled(offset: Float) {
                offsets += offset
            }

            override fun onScrollStateChanged(state: Int) {
                states += state
            }
        })
        picker.setOnItemSelectedListener { _, _, position -> selections += position }
        root.addChild("wheel", picker)
        root.layoutIfDirty(100f, 100f)
        root.dispatchAttached()
        try {
            val callbacks = UiFrame.callbackCount
            val left = InputConstants.MOUSE_BUTTON_LEFT
            root.dispatchEvent(MouseEvent.createPressEvent(50.0, 50.0, left))
            root.dispatchEvent(MouseEvent.createDragEvent(50.0, 38.0, left, 0.0, -12.0))
            assertEquals(-12f, picker.scrollOffset)
            root.cancelPointerCapture()
            root.cancelPointerCapture()
            root.dispatchEvent(MouseEvent.createReleaseEvent(50.0, 38.0, left))
            assertEquals(0f, picker.scrollOffset)
            assertEquals(0, picker.currentPosition)
            assertEquals(0, picker.targetSelectedPosition)
            assertEquals(listOf(-12f, 0f), offsets)
            assertEquals(listOf(WheelPickerWidget.SCROLL_STATE_DRAGGING, WheelPickerWidget.SCROLL_STATE_IDLE), states)
            assertTrue(selections.isEmpty())
            assertEquals(callbacks, UiFrame.callbackCount)
            picker.scrollByItems(1)
            root.cancelPointerCapture()
            assertEquals(1, picker.targetSelectedPosition)
        } finally {
            root.dispatchDetached()
        }
    }

    private class ProbePicker : WheelPickerWidget() {
        fun alignXFor(child: Widget, childWidth: Float): Float = computeItemAlignX(child, childWidth)

        fun pivotXFor(): Float = computeItemPivotX()
    }
}
