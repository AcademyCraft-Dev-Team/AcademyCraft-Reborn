package org.academy.internal.client.gui.screen

import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.event.OnClickListener
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.widget.*
import org.academy.internal.common.network.misaka.TransferDeviceOwnerPacket
import org.misaka.MisakaNetworkClient

internal class DeviceAssetUi(
    private val devicePos: BlockPos,
    private val isOwner: () -> Boolean,
    private val onClose: () -> Unit
) {
    private var candidateColumn: LinearLayoutWidget? = null
    private var confirmLabel: TextWidget? = null
    private var confirmButton: ButtonWidget? = null
    private var armedName: String? = null
    private var lastCandidates: List<String>? = null

    fun build(): FrameLayoutWidget {
        val pane = FrameLayoutWidget().apply {
            lp {
                matchParent()
            }
        }

        pane.blendQuad("back") {
            lp {
                matchParent()
            }

            alpha = 0.5f
        }

        val column = LinearLayoutWidget().apply {
            lp {
                matchParent()
                gravity(Gravity.TOP)
                margin(6f)
            }

            orientation = Orientation.VERTICAL
            spacing = 2f
        }

        val topBar = LinearLayoutWidget().apply {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(BAR_HEIGHT)
            }

            orientation = Orientation.HORIZONTAL
            spacing = 4f
        }
        topBar.add(
            "back_btn", MisakaMachineUi.localActionButton(
            "gui.academy.device_asset.back"
        ) { onClose() }.apply {
            lp {
                width(44f)
                height(BAR_HEIGHT)
            }
        })

        topBar.text(Component.translatable("gui.academy.device_asset.title").string, "title") {
            lp {
                weight(1f)
                height(12f)
                gravity(Gravity.CENTER_VERTICAL)
            }

            textSize = 8f * (0.8f)
            alpha = 0.95f
        }
        column.add("top_bar", topBar)

        column.text(Component.translatable("gui.academy.device_asset.warning").string, "warning") {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(20f)
            }

            textSize = 8f * (0.7f)
            alpha = 0.78f
        }

        column.fill(0xFFFFFFFF.toInt(), "rule") {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(1f)
            }

            alpha = 0.35f
        }

        val listHost = FrameLayoutWidget().apply {
            lp {
                weight(1f)
                widthMode(SizeMode.MATCH_PARENT)
                height(0f)
            }
        }
        val scroll = ScrollPanelWidget(Orientation.VERTICAL).apply {
            lp {
                matchParent()
                margin(0f, 1f, 0f, 1f)
            }
        }
        val rows = LinearLayoutWidget().apply {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                heightMode(SizeMode.WRAP_CONTENT)
            }

            orientation = Orientation.VERTICAL
            spacing = 1f
        }
        candidateColumn = rows
        scroll.setContent(rows)
        listHost.add("scroll", scroll)
        column.add("candidates", listHost)

        val confirmRow = LinearLayoutWidget().apply {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(BAR_HEIGHT)
            }

            orientation = Orientation.HORIZONTAL
            spacing = 4f
        }
        val armed = TextWidget(armedText()).apply {
            lp {
                weight(1f)
                height(10f)
                gravity(Gravity.CENTER_VERTICAL)
            }

            gravity = Gravity.CENTER_VERTICAL
            textSize = 8f * (0.7f)
            alpha = 0.82f
        }
        confirmLabel = armed
        confirmRow.add("armed", armed)
        val confirm = MisakaMachineUi.localActionButton(
            "gui.academy.device_asset.confirm"
        ) { sendTransfer() }.apply {
            lp {
                width(52f)
                height(BAR_HEIGHT)
            }
        }
        confirmButton = confirm
        confirmRow.add("confirm", confirm)
        column.add("confirm_row", confirmRow)

        pane.add("column", column)
        refresh(force = true)
        return pane
    }

    fun refresh(force: Boolean = false) {
        val column = candidateColumn ?: return
        val candidates = onlineCandidates()
        if (armedName != null && armedName !in candidates) {
            armedName = null
        }
        if (!force && candidates == lastCandidates) {
            refreshConfirmRow()
            return
        }
        lastCandidates = candidates
        column.clearChildren()
        if (candidates.isEmpty()) {
            column.text(Component.translatable("gui.academy.device_asset.no_targets").string, "empty") {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(16f)
                }

                textSize = 8f * (0.75f)
                alpha = 0.85f
            }
        } else {
            candidates.forEachIndexed { index, name ->
                column.add("candidate_$index", candidateRow(name))
            }
        }
        refreshConfirmRow()
    }

    private fun candidateRow(name: String): ButtonWidget {
        val selected = name == armedName
        val button = ButtonWidget()
        button.lp {
            widthMode(SizeMode.MATCH_PARENT)
            height(ROW_HEIGHT)
        }

        button.onClickListener = OnClickListener {
            armedName = if (selected) null else name
            refresh(force = true)
        }
        button.isSelected = selected
        button.background = MisakaNetworkPanelScreen.actionBackground(selected)
        button.text(name, "label") {
            lp {
                matchParent()
                gravity(Gravity.CENTER_LEFT)
                margin(4f, 0f, 4f, 0f)
            }

            gravity = Gravity.CENTER_LEFT
            textSize = 8f * (0.75f)
            alpha = if (selected) 1f else 0.85f
        }
        return button
    }

    private fun refreshConfirmRow() {
        confirmLabel?.text = armedText()
        val ready = armedName != null && isOwner()
        confirmButton?.let {
            it.isEnabled = ready
            it.alpha = if (ready) 1f else 0.4f
        }
    }

    private fun armedText(): String {
        val target = armedName
            ?: return Component.translatable("gui.academy.device_asset.pick_hint").string
        return Component.translatable("gui.academy.device_asset.armed", target).string
    }

    private fun sendTransfer() {
        val target = armedName ?: return
        if (!isOwner()) {
            return
        }
        armedName = null
        MisakaNetworkClient.send(TransferDeviceOwnerPacket(devicePos, target))
        refresh(force = true)
        onClose()
    }

    private fun onlineCandidates(): List<String> {
        val connection = Minecraft.getInstance().connection ?: return emptyList()
        val self = Minecraft.getInstance().player?.gameProfile?.name
        return connection.onlinePlayers
            .mapNotNull { it.profile.name }
            .filter { it.isNotBlank() && it != self }
            .distinct()
            .sortedWith(String.CASE_INSENSITIVE_ORDER)
    }

    companion object {
        private const val BAR_HEIGHT = 14f
        private const val ROW_HEIGHT = 14f
    }
}
