package org.academy.internal.client.gui.screen

import net.minecraft.network.chat.Component
import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.widget.LinearLayoutWidget
import org.academy.api.client.gui.widget.Widget
import org.academy.api.client.resources.R

internal object MisakaPanelBindPage {
    fun build(host: MisakaPanelHost): LinearLayoutWidget {
        val page = LinearLayoutWidget().apply {
            lp {
                matchParent()
            }

            orientation = Orientation.VERTICAL
            spacing = MisakaNetworkPanelScreen.BIND_SPACING_MINOR
            visibility = Widget.Visibility.GONE
            isEnabled = false
        }

        page.add(
            "top_bar", host.createSubmenuTopBar(
                Component.translatable("screen.academy.misaka_bind_node").string
            )
        )
        page.fill(MisakaNetworkPanelScreen.PRIMARY_FOREGROUND, "top_rule") {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(1f)
                marginBottom(1f)
            }

            alpha = 0.8f
        }

        val connectedNode = host.data.currentNodeName()
        val connectedIsNone = connectedNode.isEmpty()

        page.add(
            "body",
            MisakaPanelLayouts.scrollBody(
                spacing = MisakaNetworkPanelScreen.BIND_SPACING_MINOR
            ) {
                image(R.textures.gui.icon.icon_tonode, "icon") {
                    lp {
                        size(16f, 16f)
                    }
                }
                text(Component.translatable("screen.academy.misaka_bind_connected").string, "connected_label")
                add(
                    "connected_node",
                    host.wirelessStyleNodeRow(
                        if (connectedIsNone) {
                            Component.translatable("screen.academy.misaka_bind_none").string
                        } else {
                            connectedNode
                        },
                        isConnected = true,
                        isNone = connectedIsNone
                    ).apply {
                        lp {
                            widthMode(SizeMode.MATCH_PARENT)
                            height(MisakaNetworkPanelScreen.LIST_ITEM_HEIGHT)
                        }
                    }
                )
                text(Component.translatable("screen.academy.misaka_bind_available").string, "available_label")
                for (nodeName in host.data.availableNodes()) {
                    if (nodeName == connectedNode) {
                        continue
                    }
                    add(
                        "node_$nodeName",
                        host.wirelessStyleNodeRow(nodeName, isConnected = false, isNone = false).apply {
                            lp {
                                widthMode(SizeMode.MATCH_PARENT)
                                height(MisakaNetworkPanelScreen.LIST_ITEM_HEIGHT)
                            }
                        }
                    )
                }
            }
        )
        return page
    }
}
