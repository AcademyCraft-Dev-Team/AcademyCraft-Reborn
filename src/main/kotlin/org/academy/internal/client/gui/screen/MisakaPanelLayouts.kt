package org.academy.internal.client.gui.screen

import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.widget.FrameLayoutWidget
import org.academy.api.client.gui.widget.LinearLayoutWidget

internal object MisakaPanelLayouts {
    fun scrollBody(
        spacing: Float = MisakaNetworkPanelScreen.SPACING_MINOR,
        barWidth: Float = MisakaNetworkPanelScreen.SCROLLBAR_WIDTH,
        configureBody: LinearLayoutWidget.() -> Unit
    ): LinearLayoutWidget = standaloneRow(spacing) {
        lp {
            weight(1f)
            widthMode(SizeMode.MATCH_PARENT)
            height(0f)
        }

        val panel = scrollPanel(name = "scroll_panel") {
            lp {
                weight(1f)
                width(0f)
                heightMode(SizeMode.MATCH_PARENT)
            }

            column("content", spacing) {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    heightMode(SizeMode.WRAP_CONTENT)
                }

                configureBody()
            }
        }

        scrollBar(panel) {
            lp {
                width(barWidth)
                heightMode(SizeMode.MATCH_PARENT)
            }
        }
    }

    fun scrollTab(
        spacing: Float = MisakaNetworkPanelScreen.SPACING_MINOR,
        configureScrollBody: LinearLayoutWidget.() -> Unit
    ): FrameLayoutWidget = tabColumn(spacing) {
        add("body", scrollBody(spacing, configureBody = configureScrollBody))
    }

    fun tabColumn(
        spacing: Float = MisakaNetworkPanelScreen.SPACING_MINOR,
        configure: LinearLayoutWidget.() -> Unit
    ): FrameLayoutWidget = standaloneFrame {
        lp {
            matchParent()
        }

        column(spacing = spacing) {
            lp {
                matchParent()
            }

            configure()
        }
    }
}
