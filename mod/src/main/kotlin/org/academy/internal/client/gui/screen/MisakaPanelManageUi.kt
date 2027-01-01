package org.academy.internal.client.gui.screen

import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import net.minecraft.util.Mth
import org.academy.api.client.gui.command.FillRectDrawCommand
import org.academy.api.client.gui.drawable.ColorDrawable
import org.academy.api.client.gui.drawable.StateListDrawable
import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.event.OnClickListener
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.render.Canvas
import org.academy.api.client.gui.widget.*
import org.academy.internal.common.network.misaka.*
import org.academy.internal.server.misaka.WirelessForwardingMisakaNAT
import org.academy.internal.server.world.level.storage.MisakaNetworkAllocations
import org.misaka.MisakaNetworkClient
import java.util.*
import kotlin.math.max
import kotlin.math.roundToInt

internal object MisakaPanelManageUi {
    private const val DISCONNECT_BUTTON_WIDTH = 44f

    private val EDITABLE_PERMISSIONS = listOf(
        "ACCESS",
        "CONFIGURE",
        "MEMBER",
        "ENTITY_CONFIG",
        "SATELLITE_USE",
        "SATELLITE_MANAGE",
        "DEVICE_MANAGE",
        "ENERGY_USE",
        "DESTROY",
        "ADMIN"
    )

    class AllocSeekBar : SeekBarWidget() {
        override fun canFocus(): Boolean = true

        override fun renderInternal(context: Canvas) {
            super.renderInternal(context)
            val range = max - min
            if (width <= 0f || height <= 0f || range <= 0f) {
                return
            }
            val ratio = Mth.clamp((progress - min) / range, 0f, 1f)
            val markerX = Mth.clamp(
                width * ratio - MisakaNetworkPanelScreen.MARKER_WIDTH * 0.5f,
                0f,
                width - MisakaNetworkPanelScreen.MARKER_WIDTH
            )
            context.pose().pushPose()
            context.pose().translate(markerX, -2f)
            context.submit(
                FillRectDrawCommand(
                    MisakaNetworkPanelScreen.MARKER_WIDTH,
                    height + 4f,
                    1f,
                    1f,
                    1f,
                    context.accumulatedAlpha
                )
            )
            context.pose().popPose()
        }
    }

    fun buildManagePage(
        host: MisakaPanelHost,
        bindTitle: (TextWidget) -> Unit
    ): LinearLayoutWidget = standaloneColumn(MisakaNetworkPanelScreen.SPACING_MINOR) {
        lp {
            matchParent()
        }

        visibility = Widget.Visibility.GONE
        isEnabled = false

        add(
            "bar_top", host.createSubmenuTopBar(
                Component.translatable("screen.academy.misaka_net_manage").string,
                bindTitle
            )
        )

        fill(MisakaNetworkPanelScreen.PRIMARY_FOREGROUND, "rule_top") {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(1f)
                marginBottom(1f)
            }

            alpha = 0.8f
        }

        row("tabs", spacing = MisakaNetworkPanelScreen.SPACING_MINOR) {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(MisakaNetworkPanelScreen.LIST_ITEM_HEIGHT)
            }

            host.sistersTabButton = add(
                "sisters", tabButton(
                    host,
                    Component.translatable("screen.academy.misaka_net_tab_sisters").string,
                    MisakaPanelManageTab.SISTERS
                )
            )

            host.allocTabButton = add(
                "alloc", tabButton(
                    host,
                    Component.translatable("screen.academy.misaka_net_tab_alloc").string,
                    MisakaPanelManageTab.ALLOC
                )
            )

            host.membersTabButton = add(
                "members", tabButton(
                    host,
                    Component.translatable("screen.academy.misaka_net_tab_members").string,
                    MisakaPanelManageTab.MEMBERS
                )
            )
        }

        frame("tab_host") {
            lp {
                weight(1f)
                widthMode(SizeMode.MATCH_PARENT)
                height(0f)
            }

            host.sistersTabContent = add("tab_sisters", buildSistersTab(host))

            host.allocTabContent = add("tab_alloc", buildAllocTab(host))

            host.membersTabContent = add("tab_members", buildMembersTab(host))
        }

        host.showManageTab(MisakaPanelManageTab.SISTERS)
    }

    fun buildMembersTab(host: MisakaPanelHost): FrameLayoutWidget {

        return MisakaPanelLayouts.tabColumn {
            host.membersAccessLabel = TextWidget(formatMembersAccess(host)).apply {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(10f)
                }

                textSize = 8f * (0.72f)
                alpha = 0.78f
            }
            add("access", host.membersAccessLabel)
            add(
                "list_title",
                host.sectionLabel(Component.translatable("screen.academy.misaka_net_members_list_title").string)
            )
            add(
                "header", memberColumnsRow(
                    Component.translatable("screen.academy.misaka_net_col_name").string,
                    Component.translatable("screen.academy.misaka_net_col_role").string,
                    Component.translatable("screen.academy.misaka_net_col_perms").string,
                    header = true
                )
            )

            add(
                "list_scroll",
                MisakaPanelLayouts.scrollBody {
                    host.membersListLabel = TextWidget(formatMembersEmptyHint(host)).apply {
                        lp {
                            widthMode(SizeMode.MATCH_PARENT)
                            heightMode(SizeMode.WRAP_CONTENT)
                        }

                        textSize = 8f * (0.72f)
                        alpha = 0.7f
                    }
                    add("members_empty", host.membersListLabel)
                    host.membersListHost = LinearLayoutWidget().apply {
                        lp {
                            widthMode(SizeMode.MATCH_PARENT)
                            heightMode(SizeMode.WRAP_CONTENT)
                        }

                        orientation = Orientation.VERTICAL
                        spacing = MisakaNetworkPanelScreen.SPACING_MICRO
                        isClickable = false
                    }
                    add("members_rows", host.membersListHost)
                }
            )

            add("editor_rule", host.sectionRule())
            host.membersEditorHost = LinearLayoutWidget().apply {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    heightMode(SizeMode.WRAP_CONTENT)
                }

                orientation = Orientation.VERTICAL
                spacing = MisakaNetworkPanelScreen.SPACING_MICRO
            }
            add("editor", host.membersEditorHost)

            host.membersEditorHost.add(
                "edit_title",
                host.sectionLabel(Component.translatable("screen.academy.misaka_net_perm_edit_title").string)
            )
            host.memberTargetLabel = TextWidget(formatMemberTarget(host)).apply {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(10f)
                }

                textSize = 8f * (0.7f)
                alpha = 0.8f
            }
            host.membersEditorHost.add("target", host.memberTargetLabel)

            host.memberNameInput = TextInputWidget(16).apply {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(14f)
                }
            }
            host.membersEditorHost.add("name_input", host.memberNameInput)

            host.membersPermHintLabel = TextWidget(formatSelectedPermission(host)).apply {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(10f)
                }

                textSize = 8f * (0.68f)
                alpha = 0.72f
            }
            host.membersEditorHost.add("perm_hint", host.membersPermHintLabel)

            val actions = LinearLayoutWidget().apply {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(MisakaNetworkPanelScreen.LIST_ITEM_HEIGHT)
                }

                orientation = Orientation.HORIZONTAL
                spacing = MisakaNetworkPanelScreen.SPACING_MINOR
            }
            host.membersEditorHost.add("actions", actions)

            host.memberCycleButton = host.textActionButton(
                currentPermissionLabel(host),
                bindLabel = { host.labelCyclePermission = it }
            ) {
                if (!host.manageCanEditMembers) {
                    return@textActionButton
                }
                host.memberPermIndex =
                    (host.memberPermIndex + 1) % EDITABLE_PERMISSIONS.size
                refreshMembersTab(host)
            }.apply {
                lp {
                    weight(1.4f)
                    width(0f)
                    heightMode(SizeMode.MATCH_PARENT)
                }
            }
            host.memberGrantButton = host.textActionButton(
                Component.translatable("screen.academy.misaka_net_perm_grant").string
            ) {
                sendPermissionEdit(host, grant = true)
            }.apply {
                lp {
                    weight(1f)
                    width(0f)
                    heightMode(SizeMode.MATCH_PARENT)
                }
            }
            host.memberRevokeButton = host.textActionButton(
                Component.translatable("screen.academy.misaka_net_perm_revoke").string
            ) {
                sendPermissionEdit(host, grant = false)
            }.apply {
                lp {
                    weight(1f)
                    width(0f)
                    heightMode(SizeMode.MATCH_PARENT)
                }
            }
            actions.add("cycle_perm", host.memberCycleButton)
            actions.add("grant", host.memberGrantButton)
            actions.add("revoke", host.memberRevokeButton)
            refreshMembersTab(host)
        }
    }

    fun refreshMembersTab(host: MisakaPanelHost) {
        syncSelectedMemberName(host)
        if (host.membersListHostInitialized) {
            rebuildMemberRows(host)
        }
        if (host.membersListLabelInitialized) {
            val empty = host.manageMembers.isEmpty()
            host.membersListLabel.visibility =
                if (empty) Widget.Visibility.VISIBLE else Widget.Visibility.GONE
            host.membersListLabel.text = formatMembersEmptyHint(host)
        }
        if (host.membersAccessLabelInitialized) {
            host.membersAccessLabel.text = formatMembersAccess(host)
            host.membersAccessLabel.alpha = if (host.manageCanEditMembers) 0.78f else 0.9f
        }
        if (host.memberTargetLabelInitialized) {
            host.memberTargetLabel.text = formatMemberTarget(host)
        }
        if (host.membersPermHintLabelInitialized) {
            host.membersPermHintLabel.text = formatSelectedPermission(host)
        }
        if (host.memberEditButtonsInitialized) {
            host.labelCyclePermission.text = currentPermissionLabel(host)
        }
        refreshMemberEditControls(host)
    }

    private fun syncSelectedMemberName(host: MisakaPanelHost) {
        val typed = if (memberNameInputReady(host)) {
            host.memberNameInput.text.trim()
        } else {
            ""
        }
        if (typed.isNotEmpty()) {
            host.selectedMemberName = typed
            return
        }
        if (host.selectedMemberName.isNotEmpty()
            && host.manageMembers.none { it.name() == host.selectedMemberName }
        ) {
            host.selectedMemberName = ""
        }
    }

    private fun memberNameInputReady(host: MisakaPanelHost): Boolean {
        return try {
            host.memberNameInput
            true
        } catch (_: UninitializedPropertyAccessException) {
            false
        }
    }

    private fun rebuildMemberRows(host: MisakaPanelHost) {
        host.membersListHost.clearChildren()
        for (row in host.manageMembers) {
            val selected = row.name() == host.selectedMemberName
            val role = if (row.admin()) {
                Component.translatable("screen.academy.misaka_net_role_admin").string
            } else {
                Component.translatable("screen.academy.misaka_net_role_member").string
            }
            val perms = if (row.permissions().isEmpty()) {
                "-"
            } else {
                row.permissions().joinToString(",")
            }
            val button = ButtonWidget().apply {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(MisakaNetworkPanelScreen.LIST_ITEM_HEIGHT)
                }

                background = sisterRowBackground(selected)
                onClickListener = OnClickListener {
                    host.selectedMemberName = row.name()
                    if (memberNameInputReady(host)) {
                        host.memberNameInput.text = row.name()
                    }
                    refreshMembersTab(host)
                }
                add(
                    "cols",
                    memberColumnsRow(row.name(), role, perms, header = false, selected = selected).apply {
                        lp {
                            matchParent()
                            paddingHorizontal(2f)
                            gravity(Gravity.CENTER_VERTICAL)
                        }
                    }
                )
            }
            host.membersListHost.add("member_${row.name()}", button)
        }
    }

    private fun refreshMemberEditControls(host: MisakaPanelHost) {
        val canEdit = host.manageCanEditMembers
        val target = memberTargetName(host)
        val hasTarget = target.isNotEmpty()
        val targetingSelf = hasTarget && isLocalPlayerName(target)

        val canMutate = canEdit && hasTarget && !targetingSelf
        if (host.membersEditorHostInitialized) {
            host.membersEditorHost.alpha = if (canEdit) 1f else 0.55f
        }
        if (memberNameInputReady(host)) {
            host.memberNameInput.isEnabled = canEdit
            host.memberNameInput.alpha = if (canEdit) 1f else 0.4f
        }
        if (!host.memberEditButtonsInitialized) {
            return
        }
        setActionEnabled(host.memberCycleButton, canEdit && !targetingSelf)
        setActionEnabled(host.memberGrantButton, canMutate)
        setActionEnabled(host.memberRevokeButton, canMutate)
    }

    private fun setActionEnabled(button: ButtonWidget, enabled: Boolean) {
        button.isEnabled = enabled
        button.alpha = if (enabled) 1f else 0.35f
        button.background = hostActionBackground(enabled)
    }

    private fun hostActionBackground(enabled: Boolean): StateListDrawable {
        val resting = ColorDrawable(
            if (enabled) MisakaNetworkPanelScreen.ACTION_RESTING_PLANE else 0x22000000
        )
        return StateListDrawable().apply {
            setDefault(resting)
            if (enabled) {
                addState(Widget.HOVERED, ColorDrawable(MisakaNetworkPanelScreen.HOVER_PLANE))
                addState(Widget.FOCUSED, ColorDrawable(MisakaNetworkPanelScreen.HOVER_PLANE))
                addState(Widget.PRESSED, ColorDrawable(MisakaNetworkPanelScreen.SELECTED_PLANE))
            }
            addState(Widget.DISABLED, ColorDrawable(0x18000000))
        }
    }

    private fun memberTargetName(host: MisakaPanelHost): String {
        val typed = if (memberNameInputReady(host)) host.memberNameInput.text.trim() else ""
        return typed.ifEmpty { host.selectedMemberName.trim() }
    }

    private fun isLocalPlayerName(name: String): Boolean {
        val local = Minecraft.getInstance().player ?: return false
        return local.gameProfile.name().equals(name, ignoreCase = true)
    }

    private fun formatMembersEmptyHint(host: MisakaPanelHost): String {
        return if (host.manageMembers.isEmpty()) {
            Component.translatable("screen.academy.misaka_net_members_empty").string
        } else {
            ""
        }
    }

    private fun formatMembersAccess(host: MisakaPanelHost): String {
        return if (host.manageCanEditMembers) {
            Component.translatable("screen.academy.misaka_net_members_editable").string
        } else {
            Component.translatable("screen.academy.misaka_net_members_readonly").string
        }
    }

    private fun formatMemberTarget(host: MisakaPanelHost): String {
        val name = memberTargetName(host)
        return if (name.isEmpty()) {
            Component.translatable("screen.academy.misaka_net_target_none").string
        } else {
            Component.translatable("screen.academy.misaka_net_perm_target", name).string
        }
    }

    private fun currentPermissionLabel(host: MisakaPanelHost): String {
        val perm = EDITABLE_PERMISSIONS[host.memberPermIndex.coerceIn(0, EDITABLE_PERMISSIONS.lastIndex)]
        return Component.translatable("screen.academy.misaka_net_perm_cycle_value", perm).string
    }

    private fun formatSelectedPermission(host: MisakaPanelHost): String {
        val target = memberTargetName(host)
        return when {
            !host.manageCanEditMembers ->
                Component.translatable("screen.academy.misaka_net_perm_edit_locked").string

            target.isEmpty() ->
                Component.translatable("screen.academy.misaka_net_perm_need_name").string

            isLocalPlayerName(target) ->
                Component.translatable("screen.academy.misaka_net_perm_self_locked").string

            else ->
                Component.translatable("screen.academy.misaka_net_perm_action_hint").string
        }
    }

    private fun sendPermissionEdit(host: MisakaPanelHost, grant: Boolean) {
        if (!host.manageCanEditMembers) {
            return
        }
        val name = memberTargetName(host)
        if (name.isEmpty() || isLocalPlayerName(name)) {
            return
        }
        val perm = EDITABLE_PERMISSIONS[host.memberPermIndex.coerceIn(0, EDITABLE_PERMISSIONS.lastIndex)]
        MisakaNetworkClient.send(
            SetMisakaNetworkPermissionPacket(
                host.data.misakaUuid(),
                name,
                perm,
                grant,
                host.managePageIndex
            )
        )
    }

    private fun memberColumnsRow(
        name: String,
        role: String,
        perms: String,
        header: Boolean,
        selected: Boolean = false
    ): LinearLayoutWidget {
        val alpha = when {
            header -> 0.55f
            selected -> 1f
            else -> 0.88f
        }
        return LinearLayoutWidget().apply {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(MisakaNetworkPanelScreen.LIST_ITEM_HEIGHT)
            }

            orientation = Orientation.HORIZONTAL
            spacing = MisakaNetworkPanelScreen.SPACING_MICRO
            isClickable = false
            add("name", memberCell(name, 0.42f, alpha, header))
            add("role", memberCell(role, 0.22f, alpha, header))
            add("perms", memberCell(perms, 0.36f, alpha, header))
        }
    }

    private fun memberCell(text: String, cellWeight: Float, alpha: Float, header: Boolean): TextWidget {
        return TextWidget(text).apply {
            lp {
                weight(cellWeight)
                width(0f)
                heightMode(SizeMode.MATCH_PARENT)
                gravity(Gravity.CENTER_VERTICAL)
            }

            gravity = Gravity.CENTER_VERTICAL
            textSize = 8f * (if (header) 0.65f else 0.7f)
            this.alpha = alpha
        }
    }

    fun buildSistersTab(host: MisakaPanelHost): FrameLayoutWidget {

        return MisakaPanelLayouts.tabColumn {
            host.networkTotalMskLabel = TextWidget(formatSupply(host)).apply {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(10f)
                }

                textSize = 8f * (0.75f)
                alpha = 0.82f
            }
            add("total_msk", host.networkTotalMskLabel)
            host.networkDemandLabel = TextWidget(formatDemand(host)).apply {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(10f)
                }

                textSize = 8f * (0.75f)
                alpha = 0.82f
            }
            add("demand_msk", host.networkDemandLabel)
            host.networkSatisfactionLabel = TextWidget(formatSatisfaction(host)).apply {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(10f)
                }

                textSize = 8f * (0.75f)
                alpha = 0.82f
            }
            add("satisfaction", host.networkSatisfactionLabel)
            add(
                "header", sisterColumnsRow(
                    Component.translatable("screen.academy.misaka_net_col_serial").string,
                    Component.translatable("screen.academy.misaka_net_col_perception").string,
                    Component.translatable("screen.academy.misaka_net_col_msk").string,
                    Component.translatable("screen.academy.misaka_net_col_node").string,
                    Component.translatable("screen.academy.misaka_net_col_coverage").string,
                    Component.translatable("screen.academy.misaka_net_col_status").string,
                    header = true
                ).also { it.isClickable = false })
            fill(MisakaNetworkPanelScreen.PRIMARY_FOREGROUND, "header_rule") {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(1f)
                }

                alpha = 0.35f
                isClickable = false
            }

            host.emptySistersLabel = TextWidget(
                Component.translatable("screen.academy.misaka_net_empty").string
            ).apply {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(MisakaNetworkPanelScreen.LIST_ITEM_HEIGHT)
                }

                textSize = 8f * (0.75f)
                alpha = 0.7f
                visibility = Widget.Visibility.GONE
            }
            add("empty", host.emptySistersLabel)

            host.sistersRows = LinearLayoutWidget().apply {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    heightMode(SizeMode.WRAP_CONTENT)
                }

                orientation = Orientation.VERTICAL
                spacing = MisakaNetworkPanelScreen.SPACING_MICRO
                isClickable = false
            }
            add(
                "rows_scroll",
                MisakaPanelLayouts.scrollBody {
                    add("rows", host.sistersRows)
                }
            )
            refreshSisterRows(host)

            val selectionRow = LinearLayoutWidget().apply {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(MisakaNetworkPanelScreen.INFO_ROW_HEIGHT)
                    marginTop(MisakaNetworkPanelScreen.SPACING_MINOR)
                }

                orientation = Orientation.HORIZONTAL
                spacing = MisakaNetworkPanelScreen.SPACING_MINOR
            }
            val selectionLabel = TextWidget(selectionText(host)).apply {
                lp {
                    weight(1f)
                    height(10f)
                    gravity(Gravity.CENTER_VERTICAL)
                }

                gravity = Gravity.CENTER_VERTICAL
                textSize = 8f * (0.7f)
                alpha = 0.78f
            }
            host.sisterSelectionLabel = selectionLabel
            selectionRow.add("selection", selectionLabel)
            val disconnectButton = host.textActionButton(
                Component.translatable("screen.academy.misaka_net_disconnect").string
            ) {
                sendDisconnect(host)
            }.apply {
                lp {
                    width(DISCONNECT_BUTTON_WIDTH)
                    height(MisakaNetworkPanelScreen.INFO_ROW_HEIGHT)
                }
            }
            host.sisterDisconnectButton = disconnectButton
            selectionRow.add("disconnect", disconnectButton)
            add("selection_row", selectionRow)
            refreshSisterSelection(host)

            val pager = LinearLayoutWidget().apply {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(MisakaNetworkPanelScreen.LIST_ITEM_HEIGHT)
                }

                orientation = Orientation.HORIZONTAL
                spacing = MisakaNetworkPanelScreen.SPACING_MINOR
            }
            add("pager", pager)
            pager.add(
                "prev", host.textActionButton(
                Component.translatable("screen.academy.misaka_net_prev").string
            ) {
                if (host.managePageIndex > 0) {
                    requestManagePage(host, host.managePageIndex - 1)
                }
            }.apply {
                lp {
                    weight(1f)
                    heightMode(SizeMode.MATCH_PARENT)
                }
            })
            host.pageLabel = TextWidget("1/1").apply {
                lp {
                    weight(1f)
                    height(10f)
                    gravity(Gravity.CENTER)
                }

                gravity = Gravity.CENTER
                textSize = 8f * (0.75f)
            }
            pager.add("page", host.pageLabel)
            pager.add(
                "next", host.textActionButton(
                Component.translatable("screen.academy.misaka_net_next").string
            ) {
                val maxPage = if (host.manageTotalCount <= 0) {
                    0
                } else {
                    (host.manageTotalCount - 1) / WirelessForwardingMisakaNAT.MANAGE_PAGE_SIZE
                }
                if (host.managePageIndex < maxPage) {
                    requestManagePage(host, host.managePageIndex + 1)
                }
            }.apply {
                lp {
                    weight(1f)
                    heightMode(SizeMode.MATCH_PARENT)
                }
            })
        }
    }

    fun refreshSisterRows(host: MisakaPanelHost) {
        if (!host.sistersRowsInitialized) {
            return
        }
        host.sistersRows.clearChildren()
        for (item in host.manageSisters) {
            host.sistersRows.add("sister_${item.misakaUuid()}", sisterRow(host, item))
        }
    }

    private fun sisterRow(
        host: MisakaPanelHost,
        item: MisakaNetManageDataPacket.SisterSummary
    ): ButtonWidget {
        val selected = item.misakaUuid() == host.selectedSisterUuid
        val status = when {
            item.incapacitated() ->
                Component.translatable("screen.academy.misaka_net_incapacitated").string

            item.starving() ->
                Component.translatable("screen.academy.misaka_net_starving").string

            else ->
                Component.translatable("screen.academy.misaka_net_status_ok").string
        }
        val coverage = if (item.inCoverage()) {
            Component.translatable("screen.academy.misaka_net_coverage_in").string
        } else {
            Component.translatable("screen.academy.misaka_net_coverage_out").string
        }

        return ButtonWidget().apply {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(MisakaNetworkPanelScreen.LIST_ITEM_HEIGHT)
            }

            background = sisterRowBackground(selected)
            onClickListener = OnClickListener {
                host.selectedSisterUuid =
                    if (item.misakaUuid() == host.selectedSisterUuid) null else item.misakaUuid()
                refreshSisterSelection(host, rebuildRows = true)
            }
            add(
                "cols",
                sisterColumnsRow(
                    Component.translatable("screen.academy.misaka_serial_value", item.serial()).string,
                    item.perception().toString(),
                    String.format(Locale.ROOT, "%.1f", item.msk()),
                    item.nodeName().ifEmpty { "-" },
                    coverage,
                    status,
                    header = false,
                    coverageAccent = !item.inCoverage(),
                    statusAccent = item.incapacitated() || item.starving()
                ).apply {
                    lp {
                        matchParent()
                        paddingHorizontal(2f)
                        gravity(Gravity.CENTER_VERTICAL)
                    }
                }
            )
        }
    }

    private fun sisterRowBackground(selected: Boolean): StateListDrawable {
        val resting = ColorDrawable(
            if (selected) {
                MisakaNetworkPanelScreen.SELECTED_PLANE
            } else {
                MisakaNetworkPanelScreen.ACTION_RESTING_PLANE
            }
        )
        return StateListDrawable().apply {
            setDefault(resting)
            addState(Widget.HOVERED, ColorDrawable(MisakaNetworkPanelScreen.HOVER_PLANE))
            addState(Widget.FOCUSED, ColorDrawable(MisakaNetworkPanelScreen.HOVER_PLANE))
            addState(Widget.PRESSED, ColorDrawable(MisakaNetworkPanelScreen.SELECTED_PLANE))
        }
    }

    private fun selectedSister(host: MisakaPanelHost): MisakaNetManageDataPacket.SisterSummary? {
        val selected = host.selectedSisterUuid ?: return null
        return host.manageSisters.firstOrNull { it.misakaUuid() == selected }
    }

    private fun selectionText(host: MisakaPanelHost): String {
        val sister = selectedSister(host)
            ?: return Component.translatable("screen.academy.misaka_net_select_hint").string
        val serial = Component.translatable("screen.academy.misaka_serial_value", sister.serial()).string
        if (sister.misakaUuid() == host.data.misakaUuid()) {
            return Component.translatable("screen.academy.misaka_net_select_console", serial).string
        }
        return Component.translatable("screen.academy.misaka_net_selected", serial).string
    }

    private fun canDisconnectSelection(host: MisakaPanelHost): Boolean {
        val sister = selectedSister(host) ?: return false
        return sister.misakaUuid() != host.data.misakaUuid()
    }

    fun refreshSisterSelection(host: MisakaPanelHost, rebuildRows: Boolean = false) {
        if (host.selectedSisterUuid != null && selectedSister(host) == null) {
            host.selectedSisterUuid = null
        }
        host.sisterSelectionLabel?.text = selectionText(host)
        val enabled = canDisconnectSelection(host)
        host.sisterDisconnectButton?.let {
            it.isEnabled = enabled
            it.alpha = if (enabled) 1f else 0.4f
        }
        if (rebuildRows) {
            refreshSisterRows(host)
        }
    }

    private fun sendDisconnect(host: MisakaPanelHost) {
        if (!canDisconnectSelection(host)) {
            return
        }
        val target = host.selectedSisterUuid ?: return
        host.selectedSisterUuid = null
        MisakaNetworkClient.send(
            DisconnectMisakaFromNetworkPacket(
                host.data.misakaUuid(),
                target,
                host.managePageIndex
            )
        )
    }

    fun sisterColumnsRow(
        serial: String,
        perception: String,
        msk: String,
        node: String,
        coverage: String,
        status: String,
        header: Boolean,
        coverageAccent: Boolean = false,
        statusAccent: Boolean = false
    ): LinearLayoutWidget {
        val row = LinearLayoutWidget().apply {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(if (header) 10f else MisakaNetworkPanelScreen.LIST_ITEM_HEIGHT)
            }

            orientation = Orientation.HORIZONTAL
            spacing = MisakaNetworkPanelScreen.SPACING_MINOR
        }

        fun cell(text: String, cellWidth: Float, accent: Boolean = false): TextWidget = TextWidget(text).apply {
            lp {
                width(cellWidth)
                height(10f)
                gravity(Gravity.CENTER_VERTICAL)
            }

            gravity = Gravity.CENTER_VERTICAL
            textSize = 8f * (0.7f)
            alpha = if (header) 0.62f else if (accent) 1f else 0.9f
            if (accent) {
                rgb(
                    ((MisakaNetworkPanelScreen.ACCENT_WARNING shr 16) and 0xFF) / 255f,
                    ((MisakaNetworkPanelScreen.ACCENT_WARNING shr 8) and 0xFF) / 255f,
                    (MisakaNetworkPanelScreen.ACCENT_WARNING and 0xFF) / 255f
                )
            }
        }
        row.add("serial", cell(serial, MisakaNetworkPanelScreen.COL_SERIAL))
        row.add("perception", cell(perception, MisakaNetworkPanelScreen.COL_PERCEPTION))
        row.add("msk", cell(msk, MisakaNetworkPanelScreen.COL_MSK))
        row.text(node, "node") {
            lp {
                weight(1f)
                height(10f)
                gravity(Gravity.CENTER_VERTICAL)
            }

            gravity = Gravity.CENTER_VERTICAL
            textSize = 8f * (0.7f)
            alpha = if (header) 0.62f else 0.9f
        }
        row.add("coverage", cell(coverage, MisakaNetworkPanelScreen.COL_COVERAGE, coverageAccent))
        row.add("status", cell(status, MisakaNetworkPanelScreen.COL_STATUS, statusAccent))
        return row
    }

    fun buildAllocTab(host: MisakaPanelHost): FrameLayoutWidget {
        val root = MisakaPanelLayouts.tabColumn {
            host.allocatedLabel = TextWidget(
                Component.translatable("screen.academy.misaka_net_allocated", 0).string
            ).apply {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(10f)
                }

                textSize = 8f * (0.75f)
                alpha = 0.82f
            }
            add("allocated", host.allocatedLabel)
            add(
                "rows_scroll",
                MisakaPanelLayouts.scrollBody {
                    host.allocRowsHost = LinearLayoutWidget().apply {
                        lp {
                            widthMode(SizeMode.MATCH_PARENT)
                            heightMode(SizeMode.WRAP_CONTENT)
                        }

                        orientation = Orientation.VERTICAL
                        spacing = MisakaNetworkPanelScreen.SPACING_MINOR
                        isClickable = false
                    }
                    add("alloc_rows", host.allocRowsHost)
                }
            )
        }
        root.visibility = Widget.Visibility.GONE
        root.isEnabled = false
        return root
    }

    fun refreshAllocTab(host: MisakaPanelHost) {
        host.allocSeekBars.clear()
        host.allocInputs.clear()
        host.allocRowsHost.clearChildren()

        if (!host.manageIntegrated) {
            host.allocRowsHost.text(
                Component.translatable("screen.academy.misaka_net_alloc_locked_unintegrated").string,
                "locked"
            ) {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    heightMode(SizeMode.WRAP_CONTENT)
                }

                textSize = 8f * (0.72f)
                alpha = 0.78f
            }
            if (host.allocatedLabelInitialized) {
                host.allocatedLabel.text = Component.translatable(
                    "screen.academy.misaka_net_allocated",
                    0
                ).string
            }
            return
        }

        for (member in host.manageMembers) {
            if (!host.localPlayerPercents.containsKey(member.playerUuid())) {
                host.localPlayerPercents[member.playerUuid()] = 0
            }
        }
        for (member in host.manageMembers) {
            host.allocRowsHost.add(
                "player_${member.playerUuid()}",
                allocPlayerRow(host, member.playerUuid(), member.name())
            )
        }
        for ((uuid, _) in host.localPlayerPercents.toList()) {
            if (host.manageMembers.none { it.playerUuid() == uuid }) {
                host.allocRowsHost.add(
                    "player_$uuid",
                    allocPlayerRow(host, uuid, uuid.toString().take(8))
                )
            }
        }
        if (host.allocatedLabelInitialized) {
            host.allocatedLabel.text = Component.translatable(
                "screen.academy.misaka_net_allocated",
                MisakaNetworkAllocations.sum(host.localPlayerPercents)
            ).string
        }
    }

    fun allocPlayerRow(host: MisakaPanelHost, playerUuid: UUID, displayName: String): FrameLayoutWidget {
        val row = FrameLayoutWidget().apply {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(MisakaNetworkPanelScreen.ALLOC_ROW_HEIGHT)
            }

            background = ColorDrawable(MisakaNetworkPanelScreen.ROW_PLANE)
        }
        val column = LinearLayoutWidget().apply {
            lp {
                matchParent()
                padding(4f, 3f)
                gravity(Gravity.CENTER_VERTICAL)
            }

            orientation = Orientation.VERTICAL
            spacing = MisakaNetworkPanelScreen.SPACING_MICRO
        }
        row.add("column", column)

        val heading = LinearLayoutWidget().apply {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(MisakaNetworkPanelScreen.INPUT_HEIGHT)
            }

            orientation = Orientation.HORIZONTAL
            spacing = MisakaNetworkPanelScreen.SPACING_MINOR
        }
        column.add("heading", heading)
        heading.text(displayName, "label") {
            lp {
                weight(1f)
                height(MisakaNetworkPanelScreen.INPUT_HEIGHT)
                gravity(Gravity.CENTER_VERTICAL)
            }

            gravity = Gravity.CENTER_VERTICAL
            textSize = 8f * (0.7f)
        }

        val valueGroup = LinearLayoutWidget().apply {
            lp {
                height(MisakaNetworkPanelScreen.INPUT_HEIGHT)
                gravity(Gravity.CENTER_VERTICAL)
            }

            orientation = Orientation.HORIZONTAL
            spacing = 1f
        }
        heading.add("value", valueGroup)

        val input = TextInputWidget(3).apply {
            lp {
                size(MisakaNetworkPanelScreen.INPUT_WIDTH, MisakaNetworkPanelScreen.INPUT_HEIGHT)
                gravity(Gravity.CENTER)
            }

            setInputValidator { text -> text.isEmpty() || text.all { it.isDigit() } }
            text = (host.localPlayerPercents[playerUuid] ?: 0).toString()
        }
        host.allocInputs[playerUuid] = input
        valueGroup.add("input", input)
        valueGroup.text(Component.translatable("screen.academy.misaka_net_pct").string, "pct") {
            lp {
                size(MisakaNetworkPanelScreen.PCT_WIDTH, MisakaNetworkPanelScreen.INPUT_HEIGHT)
                gravity(Gravity.CENTER)
            }

            textSize = 8f * (0.7f)
            alpha = 0.82f
        }

        val seek = AllocSeekBar().apply {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(MisakaNetworkPanelScreen.SLIDER_HEIGHT)
            }

            setMin(0f)
            setMax(100f)
            setProgress((host.localPlayerPercents[playerUuid] ?: 0).toFloat())
            setKeyProgressIncrement(1)
            setBackgroundColor(MisakaNetworkPanelScreen.SLIDER_TRACK)
            setProgressColor(MisakaNetworkPanelScreen.PRIMARY_FOREGROUND)
        }
        host.allocSeekBars[playerUuid] = seek
        column.add("seek", seek)

        seek.setOnSeekBarChangeListener(object : SeekBarWidget.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBarWidget, progress: Float, fromUser: Boolean) {
                if (host.suppressAllocCallbacks || !fromUser) {
                    return
                }
                setLocalPlayerPercent(host, playerUuid, progress.roundToInt())
                val clamped = host.localPlayerPercents[playerUuid] ?: 0
                if (seekBar.progress.roundToInt() != clamped) {
                    host.suppressAllocCallbacks = true
                    seekBar.setProgress(clamped.toFloat())
                    host.suppressAllocCallbacks = false
                }
                syncAllocInput(host, playerUuid)
            }

            override fun onStartTrackingTouch(seekBar: SeekBarWidget) = Unit

            override fun onStopTrackingTouch(seekBar: SeekBarWidget) {
                if (!host.suppressAllocCallbacks) {
                    commitAllocations(host)
                }
            }
        })
        input.setOnFocusLost {
            if (host.suppressAllocCallbacks) {
                return@setOnFocusLost
            }
            val parsed = input.text.toIntOrNull() ?: (host.localPlayerPercents[playerUuid] ?: 0)
            setLocalPlayerPercent(host, playerUuid, parsed)
            syncAllocWidgetsFromLocal(host, playerUuid)
            commitAllocations(host)
        }
        return row
    }

    fun setLocalPlayerPercent(host: MisakaPanelHost, playerUuid: UUID, requested: Int) {
        val others = MisakaNetworkAllocations.sum(host.localPlayerPercents) -
                (host.localPlayerPercents[playerUuid] ?: 0)
        host.localPlayerPercents[playerUuid] = max(0, minOf(100 - others, requested))
        if (host.allocatedLabelInitialized) {
            host.allocatedLabel.text = Component.translatable(
                "screen.academy.misaka_net_allocated",
                MisakaNetworkAllocations.sum(host.localPlayerPercents)
            ).string
        }
    }

    fun syncAllocInput(host: MisakaPanelHost, playerUuid: UUID) {
        host.suppressAllocCallbacks = true
        host.allocInputs[playerUuid]?.text = (host.localPlayerPercents[playerUuid] ?: 0).toString()
        host.suppressAllocCallbacks = false
    }

    fun syncAllocWidgetsFromLocal(host: MisakaPanelHost, playerUuid: UUID) {
        host.suppressAllocCallbacks = true
        val value = (host.localPlayerPercents[playerUuid] ?: 0).toFloat()
        host.allocSeekBars[playerUuid]?.setProgress(value)
        host.allocInputs[playerUuid]?.text = value.toInt().toString()
        host.suppressAllocCallbacks = false
    }

    fun commitAllocations(host: MisakaPanelHost) {
        if (!host.manageIntegrated) {
            return
        }
        val clamped = MisakaNetworkAllocations.clampPlayerPercents(host.localPlayerPercents)
        host.localPlayerPercents.clear()
        host.localPlayerPercents.putAll(clamped)
        for (uuid in host.allocSeekBars.keys) {
            syncAllocWidgetsFromLocal(host, uuid)
        }
        if (host.allocatedLabelInitialized) {
            host.allocatedLabel.text = Component.translatable(
                "screen.academy.misaka_net_allocated",
                MisakaNetworkAllocations.sum(host.localPlayerPercents)
            ).string
        }
        MisakaNetworkClient.send(
            SetMisakaNetworkAllocationPacket(
                host.data.misakaUuid(),
                host.localPlayerPercents,
                host.managePageIndex
            )
        )
    }

    fun requestManagePage(host: MisakaPanelHost, page: Int) {
        MisakaNetworkClient.send(RequestMisakaNetManagePacket(host.data.misakaUuid(), page))
    }

    fun refreshNetworkMetrics(host: MisakaPanelHost) {
        if (host.networkTotalMskLabelInitialized) {
            host.networkTotalMskLabel.text = formatSupply(host)
        }
        if (host.networkDemandLabelInitialized) {
            host.networkDemandLabel.text = formatDemand(host)
        }
        if (host.networkSatisfactionLabelInitialized) {
            host.networkSatisfactionLabel.text = formatSatisfaction(host)
        }
    }

    private fun formatSupply(host: MisakaPanelHost): String {
        val idle = (host.manageTotalMsk - host.managePriorityAllocatedMsk - host.manageSharedAllocatedMsk)
            .coerceAtLeast(0f)
        return Component.translatable(
            "screen.academy.misaka_supply_pools_label",
            String.format(Locale.ROOT, "%.1f", host.manageTotalMsk),
            String.format(Locale.ROOT, "%.1f", host.managePriorityAllocatedMsk),
            String.format(Locale.ROOT, "%.1f", host.manageSharedAllocatedMsk),
            String.format(Locale.ROOT, "%.1f", idle)
        ).string
    }

    private fun formatDemand(host: MisakaPanelHost): String =
        Component.translatable(
            "screen.academy.misaka_demand_label",
            String.format(Locale.ROOT, "%.1f", host.manageDemandMsk)
        ).string

    private fun formatSatisfaction(host: MisakaPanelHost): String {
        val pct = (host.manageYourSatisfaction.coerceIn(0f, 1f) * 100f).roundToInt()
        return Component.translatable(
            "screen.academy.misaka_satisfaction_label",
            pct,
            String.format(Locale.ROOT, "%.1f", host.manageYourAllocatedMsk)
        ).string
    }

    fun tabButton(host: MisakaPanelHost, text: String, tab: MisakaPanelManageTab): ButtonWidget {
        val button = ButtonWidget().apply {
            lp {
                weight(1f)
                heightMode(SizeMode.MATCH_PARENT)
            }

            background = host.actionBackground(host.manageTab == tab)
            onClickListener = { host.showManageTab(tab) }
        }

        button.text(text, "label") {
            lp {
                matchParent()
                gravity(Gravity.CENTER)
            }

            gravity = Gravity.CENTER
            textSize = 8f * (0.75f)
            alpha = 0.82f
        }
        return button
    }
}
