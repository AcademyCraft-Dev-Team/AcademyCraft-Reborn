package org.academy.internal.client.gui.screen

import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.widget.LinearLayoutWidget
import org.academy.api.client.gui.widget.ScrollBarWidget
import org.academy.api.client.gui.widget.ScrollPanelWidget

internal object MisakaPanelLayouts {
    fun scrollBody(
        spacing: Float = MisakaNetworkPanelScreen.SPACING_MINOR,
        barWidth: Float = MisakaNetworkPanelScreen.SCROLLBAR_WIDTH,
        configureBody: LinearLayoutWidget.() -> Unit
    ): LinearLayoutWidget {
        val listHost = LinearLayoutWidget().apply {
            orientation = Orientation.HORIZONTAL
            this.spacing = spacing
            layoutParams = LinearLayoutWidget.LayoutParams()
                .weight(1f)
                .widthMode(SizeMode.MATCH_PARENT)
                .height(0f)
        }

        val scrollHost = FrameLayoutWidget().apply {
            layoutParams = LinearLayoutWidget.LayoutParams()
                .weight(1f)
                .width(0f)
                .heightMode(SizeMode.MATCH_PARENT)
        }
        val scrollPanel = ScrollPanelWidget(Orientation.VERTICAL).apply {
            layoutParams = FrameLayoutWidget.LayoutParams().sizeMode(SizeMode.MATCH_PARENT)
        }
        scrollHost.addChild("scroll_panel", scrollPanel)
        listHost.addChild("scroll_host", scrollHost)
        listHost.addChild(
            "scroll_bar",
            ScrollBarWidget(scrollPanel, Orientation.VERTICAL).apply {
                layoutParams = LinearLayoutWidget.LayoutParams()
                    .width(barWidth)
                    .heightMode(SizeMode.MATCH_PARENT)
            }
        )
        val body = LinearLayoutWidget().apply {
            orientation = Orientation.VERTICAL
            this.spacing = spacing
            layoutParams = FrameLayoutWidget.LayoutParams()
                .widthMode(SizeMode.MATCH_PARENT)
                .heightMode(SizeMode.WRAP_CONTENT)
            configureBody()
        }
        scrollPanel.setContent(body)
        return listHost
    }

    fun scrollTab(
        spacing: Float = MisakaNetworkPanelScreen.SPACING_MINOR,
        configureScrollBody: LinearLayoutWidget.() -> Unit
    ): FrameLayoutWidget {
        val root = FrameLayoutWidget().apply {
            layoutParams = FrameLayoutWidget.LayoutParams().sizeMode(SizeMode.MATCH_PARENT)
        }
        val column = LinearLayoutWidget().apply {
            orientation = Orientation.VERTICAL
            this.spacing = spacing
            layoutParams = FrameLayoutWidget.LayoutParams().sizeMode(SizeMode.MATCH_PARENT)
        }
        root.addChild("column", column)
        column.addChild("body", scrollBody(spacing, configureBody = configureScrollBody))
        return root
    }

    fun tabColumn(
        spacing: Float = MisakaNetworkPanelScreen.SPACING_MINOR,
        configure: LinearLayoutWidget.() -> Unit
    ): FrameLayoutWidget {
        val root = FrameLayoutWidget().apply {
            layoutParams = FrameLayoutWidget.LayoutParams().sizeMode(SizeMode.MATCH_PARENT)
        }
        val column = LinearLayoutWidget().apply {
            orientation = Orientation.VERTICAL
            this.spacing = spacing
            layoutParams = FrameLayoutWidget.LayoutParams().sizeMode(SizeMode.MATCH_PARENT)
            configure()
        }
        root.addChild("column", column)
        return root
    }
}
