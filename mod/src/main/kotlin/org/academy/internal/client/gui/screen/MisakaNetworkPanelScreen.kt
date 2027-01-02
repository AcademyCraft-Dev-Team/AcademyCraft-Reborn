package org.academy.internal.client.gui.screen

import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import org.academy.api.client.gui.drawable.ColorDrawable
import org.academy.api.client.gui.drawable.StateListDrawable
import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.event.OnClickListener
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.screen.UiScreen
import org.academy.api.client.gui.text.model.Ellipsize
import org.academy.api.client.gui.util.WirelessPanelUtil
import org.academy.api.client.gui.widget.*
import org.academy.api.client.resources.R
import org.academy.internal.common.network.misaka.*
import org.academy.internal.common.world.entity.misaka.WanderStyle
import org.academy.internal.server.misaka.WirelessForwardingMisakaNAT
import org.misaka.MisakaNetworkClient
import java.util.*

class MisakaNetworkPanelScreen(
    override val data: MisakaPanelDataPacket
) : UiScreen(Component.translatable("screen.academy.misaka_network_panel")), MisakaPanelHost {

    private lateinit var pageMain: LinearLayoutWidget
    private lateinit var pageBind: LinearLayoutWidget
    private lateinit var pageManage: LinearLayoutWidget
    override lateinit var sistersTabContent: FrameLayoutWidget
    override lateinit var allocTabContent: FrameLayoutWidget
    override lateinit var allocRowsHost: LinearLayoutWidget
    override lateinit var membersTabContent: FrameLayoutWidget
    override var manageSisters: List<MisakaNetManageDataPacket.SisterSummary> = emptyList()
    override lateinit var sistersRows: LinearLayoutWidget
    override var selectedSisterUuid: UUID? = null
    override var sisterSelectionLabel: TextWidget? = null
    override var sisterDisconnectButton: ButtonWidget? = null
    override lateinit var pageLabel: TextWidget
    override lateinit var allocatedLabel: TextWidget
    override lateinit var sistersTabButton: ButtonWidget
    override lateinit var allocTabButton: ButtonWidget
    override lateinit var membersTabButton: ButtonWidget
    override lateinit var emptySistersLabel: TextWidget
    override lateinit var networkTotalMskLabel: TextWidget
    override lateinit var networkDemandLabel: TextWidget
    override lateinit var networkSatisfactionLabel: TextWidget
    override lateinit var membersListLabel: TextWidget
    override lateinit var membersListHost: LinearLayoutWidget
    override lateinit var membersAccessLabel: TextWidget
    override lateinit var memberTargetLabel: TextWidget
    override lateinit var membersPermHintLabel: TextWidget
    private lateinit var labelManageTitle: TextWidget
    override lateinit var labelCyclePermission: TextWidget
    override lateinit var memberCycleButton: ButtonWidget
    override lateinit var memberGrantButton: ButtonWidget
    override lateinit var memberRevokeButton: ButtonWidget
    override lateinit var membersEditorHost: LinearLayoutWidget

    override var manageTab = MisakaPanelManageTab.SISTERS
    override var managePageIndex = 0
    override var manageTotalCount = 0
    override var manageTotalMsk = 0f
    override var manageDemandMsk = 0f
    override var manageYourAllocatedMsk = 0f
    override var manageYourSatisfaction = 1f
    override var managePriorityAllocatedMsk = 0f
    override var manageSharedAllocatedMsk = 0f
    override var manageAdminNames: List<String> = emptyList()
    override var manageMembers: List<MisakaNetManageDataPacket.MemberSummary> = emptyList()
    override var manageCanEditMembers = false
    override var memberPermIndex = 0
    override var selectedMemberName: String = ""
    override var manageIntegrated = false
    override var localPlayerPercents: MutableMap<UUID, Int> = linkedMapOf()
    override val allocSeekBars: MutableMap<UUID, SeekBarWidget> = linkedMapOf()
    override val allocInputs: MutableMap<UUID, TextInputWidget> = linkedMapOf()
    override var suppressAllocCallbacks = false
    override lateinit var memberNameInput: TextInputWidget

    override val screenTitle: String
        get() = title.string

    override val sistersRowsInitialized: Boolean
        get() = ::sistersRows.isInitialized

    override val allocatedLabelInitialized: Boolean
        get() = ::allocatedLabel.isInitialized

    override val networkTotalMskLabelInitialized: Boolean
        get() = ::networkTotalMskLabel.isInitialized

    override val networkDemandLabelInitialized: Boolean
        get() = ::networkDemandLabel.isInitialized

    override val networkSatisfactionLabelInitialized: Boolean
        get() = ::networkSatisfactionLabel.isInitialized

    override val membersListLabelInitialized: Boolean
        get() = ::membersListLabel.isInitialized

    override val membersListHostInitialized: Boolean
        get() = ::membersListHost.isInitialized

    override val membersAccessLabelInitialized: Boolean
        get() = ::membersAccessLabel.isInitialized

    override val memberTargetLabelInitialized: Boolean
        get() = ::memberTargetLabel.isInitialized

    override val membersPermHintLabelInitialized: Boolean
        get() = ::membersPermHintLabel.isInitialized

    override val memberEditButtonsInitialized: Boolean
        get() = ::memberGrantButton.isInitialized
                && ::memberRevokeButton.isInitialized
                && ::memberCycleButton.isInitialized

    override val membersEditorHostInitialized: Boolean
        get() = ::membersEditorHost.isInitialized

    override fun onInit() {
        root.apply {
            frame("panel") {
                lp {
                    gravity(Gravity.CENTER)
                    size(PANEL_WIDTH, PANEL_HEIGHT)
                }

                blendQuad("background") {
                    lp {
                        matchParent()
                    }

                    alpha = 0.5f
                }

                fill(PRIMARY_FOREGROUND, "rule_top") {
                    lp {
                        gravity(Gravity.TOP)
                        height(1f)
                        widthMode(SizeMode.MATCH_PARENT)
                        marginHorizontal(4f)
                    }
                }

                fill(PRIMARY_FOREGROUND, "rule_bottom") {
                    lp {
                        gravity(Gravity.BOTTOM)
                        height(1f)
                        widthMode(SizeMode.MATCH_PARENT)
                        marginHorizontal(4f)
                    }

                    alpha = 0.7f
                }

                frame("page_host") {
                    lp {
                        matchParent()
                        padding(PANEL_INSET, 7f)
                    }

                    val host = this@MisakaNetworkPanelScreen
                    pageMain = add("page_main", MisakaPanelMainPage.build(host))

                    pageBind = add("page_bind", MisakaPanelBindPage.build(host))

                    pageManage = add("page_manage", MisakaPanelManageUi.buildManagePage(host) {
                        labelManageTitle = it
                    })
                }
            }
        }

        showMainPage()
    }

    fun applyManageData(packet: MisakaNetManageDataPacket) {
        if (packet.misakaUuid() != data.misakaUuid()) {
            return
        }
        managePageIndex = packet.pageIndex()
        labelManageTitle.apply {
            text = listOf(Component.translatable("screen.academy.misaka_net_manage").string, packet.networkLabel())
                .filter { it.isNotBlank() }.joinToString("  ")
            tooltipText = text
            ellipsize = Ellipsize.END
        }
        manageTotalCount = packet.totalCount()
        manageTotalMsk = packet.totalMskPerSecond()
        manageDemandMsk = packet.totalDemandMsk()
        manageYourAllocatedMsk = packet.yourAllocatedMsk()
        manageYourSatisfaction = packet.yourSatisfaction()
        managePriorityAllocatedMsk = packet.priorityAllocatedMsk()
        manageSharedAllocatedMsk = packet.sharedAllocatedMsk()
        manageAdminNames = packet.adminNames()
        manageMembers = packet.members()
        manageCanEditMembers = packet.viewerCanEditMembers()
        manageIntegrated = packet.integrated()
        localPlayerPercents = LinkedHashMap()
        for (pp in packet.playerPercents()) {
            localPlayerPercents[pp.playerUuid()] = pp.percent()
        }
        manageSisters = packet.sisters()
        MisakaPanelManageUi.refreshSisterRows(this)
        MisakaPanelManageUi.refreshSisterSelection(this)
        MisakaPanelManageUi.refreshNetworkMetrics(this)
        MisakaPanelManageUi.refreshMembersTab(this)
        if (::emptySistersLabel.isInitialized) {
            val empty = manageTotalCount <= 0
            emptySistersLabel.visibility =
                if (empty) Widget.Visibility.VISIBLE else Widget.Visibility.GONE
            sistersRows.visibility =
                if (empty) Widget.Visibility.GONE else Widget.Visibility.VISIBLE
        }
        if (::pageLabel.isInitialized) {
            val pages =
                if (manageTotalCount <= 0) 1 else (manageTotalCount + WirelessForwardingMisakaNAT.MANAGE_PAGE_SIZE - 1) /
                        WirelessForwardingMisakaNAT.MANAGE_PAGE_SIZE
            pageLabel.text = Component.translatable(
                "screen.academy.misaka_net_page",
                managePageIndex + 1,
                pages
            ).string
        }
        MisakaPanelManageUi.refreshAllocTab(this)
    }

    override fun createSubmenuTopBar(
        titleText: String,
        bindTitle: (TextWidget) -> Unit
    ): LinearLayoutWidget = standaloneRow(SPACING_MINOR) {
        lp {
            widthMode(SizeMode.MATCH_PARENT)
            height(LIST_ITEM_HEIGHT)
        }

        button("back") {
            lp {
                size(16f, 16f)
                gravity(Gravity.CENTER_VERTICAL)
            }

            onClick { showMainPage() }

            image(R.textures.gui.icon.arrow, "arrow") {
                lp {
                    matchParent()
                }
            }
        }

        val label = text(titleText, "title") {
            lp {
                weight(1f)
                height(10f)
                gravity(Gravity.CENTER)
            }

            gravity = Gravity.CENTER
        }

        bindTitle(label)
    }

    override fun manageMenuEntry(): ButtonWidget = menuEntry(
        R.textures.gui.icon.icon_node,
        Component.translatable("screen.academy.misaka_net_manage").string,
        ::showManagePage
    )

    override fun bindMenuEntry(): ButtonWidget = menuEntry(
        R.textures.gui.icon.icon_tonode,
        Component.translatable("screen.academy.misaka_bind_node").string,
        ::showBindPage
    ) {
        text(
            Component.translatable("screen.academy.misaka_bind_node_count", data.availableNodes().size).string,
            "count"
        ) {
            lp {
                height(10f)
                gravity(Gravity.CENTER_VERTICAL)
            }

            textSize = 8f * 0.75f
            alpha = 0.7f
        }
    }

    private fun menuEntry(
        icon: ResourceLocation,
        label: String,
        open: () -> Unit,
        extra: LinearLayoutWidget.() -> Unit = {}
    ): ButtonWidget = ButtonWidget().apply {
        lp {
            widthMode(SizeMode.MATCH_PARENT)
            height(LIST_ITEM_HEIGHT)
        }

        background = actionBackground(false)

        onClick(open)

        row("content", spacing = SPACING_MINOR) {
            lp {
                matchParent()
                paddingHorizontal(7f)
                gravity(Gravity.CENTER_VERTICAL)
            }

            image(icon, "icon") {
                lp {
                    size(14f, 14f)
                    gravity(Gravity.CENTER)
                }
            }

            text(label, "label") {
                lp {
                    weight(1f)
                    height(10f)
                    gravity(Gravity.CENTER_VERTICAL)
                }

                textSize = 8f * 0.75f
                alpha = 0.82f
            }

            extra()

            text(">", "chevron") {
                lp {
                    height(10f)
                    gravity(Gravity.CENTER_VERTICAL)
                }

                gravity = Gravity.CENTER_VERTICAL
                alpha = 0.82f
            }
        }
    }

    override fun showMainPage() {
        pageMain.visibility = Widget.Visibility.VISIBLE
        pageMain.isEnabled = true
        pageBind.visibility = Widget.Visibility.GONE
        pageBind.isEnabled = false
        pageManage.visibility = Widget.Visibility.GONE
        pageManage.isEnabled = false
    }

    override fun showBindPage() {
        pageMain.visibility = Widget.Visibility.GONE
        pageMain.isEnabled = false
        pageBind.visibility = Widget.Visibility.VISIBLE
        pageBind.isEnabled = true
        pageManage.visibility = Widget.Visibility.GONE
        pageManage.isEnabled = false
    }

    override fun showManagePage() {
        pageMain.visibility = Widget.Visibility.GONE
        pageMain.isEnabled = false
        pageBind.visibility = Widget.Visibility.GONE
        pageBind.isEnabled = false
        pageManage.visibility = Widget.Visibility.VISIBLE
        pageManage.isEnabled = true
        showManageTab(MisakaPanelManageTab.SISTERS)
        MisakaPanelManageUi.requestManagePage(this, 0)
    }

    override fun showManageTab(tab: MisakaPanelManageTab) {
        manageTab = tab
        sistersTabContent.visibility =
            if (tab == MisakaPanelManageTab.SISTERS) Widget.Visibility.VISIBLE else Widget.Visibility.GONE
        sistersTabContent.isEnabled = tab == MisakaPanelManageTab.SISTERS
        allocTabContent.visibility =
            if (tab == MisakaPanelManageTab.ALLOC) Widget.Visibility.VISIBLE else Widget.Visibility.GONE
        allocTabContent.isEnabled = tab == MisakaPanelManageTab.ALLOC
        membersTabContent.visibility =
            if (tab == MisakaPanelManageTab.MEMBERS) Widget.Visibility.VISIBLE else Widget.Visibility.GONE
        membersTabContent.isEnabled = tab == MisakaPanelManageTab.MEMBERS
        if (::sistersTabButton.isInitialized) {
            sistersTabButton.background = actionBackground(tab == MisakaPanelManageTab.SISTERS)
            allocTabButton.background = actionBackground(tab == MisakaPanelManageTab.ALLOC)
            membersTabButton.background = actionBackground(tab == MisakaPanelManageTab.MEMBERS)
        }
    }

    override fun wirelessStyleNodeRow(
        nodeName: String,
        isConnected: Boolean,
        isNone: Boolean
    ): FrameLayoutWidget {
        return WirelessPanelUtil.nodeRow(
            nodeName = nodeName,
            isConnected = isConnected,
            isNone = isNone,
            onConnect = {
                MisakaNetworkClient.send(SetMisakaNetworkNodePacket(data.entityUuid(), nodeName))
            },
            onDisconnect = {
                MisakaNetworkClient.send(SetMisakaNetworkNodePacket(data.entityUuid(), ""))
            }
        )
    }

    private fun infoLine(configure: LinearLayoutWidget.() -> Unit): FrameLayoutWidget = standaloneFrame {
        lp {
            widthMode(SizeMode.MATCH_PARENT)
            height(INFO_ROW_HEIGHT)
        }

        background = ColorDrawable(ROW_PLANE)

        row("content", spacing = SPACING_MINOR) {
            lp {
                matchParent()
                paddingHorizontal(7f)
                gravity(Gravity.CENTER_VERTICAL)
            }

            configure()
        }
    }

    override fun infoRow(label: String, value: String): FrameLayoutWidget = infoLine {
        text(label, "label") {
            lp {
                weight(1f)
                height(10f)
                gravity(Gravity.CENTER_LEFT)
            }

            gravity = Gravity.CENTER_LEFT
            textSize = 8f * (0.75f)
            alpha = 0.82f
        }

        text(value, "value") {
            lp {
                height(10f)
                gravity(Gravity.CENTER_RIGHT)
            }

            gravity = Gravity.CENTER_RIGHT
            textSize = 8f * (0.75f)
        }
    }

    override fun statusLine(text: String, accent: Int): FrameLayoutWidget = infoLine {
        fill(accent, "marker") {
            lp {
                size(6.5f, 6.5f)
                gravity(Gravity.CENTER_VERTICAL)
            }

        }

        text(text, "label") {
            lp {
                weight(1f)
                height(10f)
                gravity(Gravity.CENTER_VERTICAL)
            }

            gravity = Gravity.CENTER_VERTICAL
            textSize = 8f * (0.75f)
        }
    }

    override fun sectionLabel(text: String): TextWidget = TextWidget(text).apply {
        lp {
            widthMode(SizeMode.MATCH_PARENT)
            height(8f)
        }

        textSize = 8f * (0.75f)
        alpha = 0.7f
    }

    override fun sectionRule(): FillWidget = FillWidget(PRIMARY_FOREGROUND).apply {
        lp {
            widthMode(SizeMode.MATCH_PARENT)
            height(1f)
            marginTop(2f)
            marginBottom(1f)
        }

        alpha = 0.35f
    }

    override fun styleButton(style: WanderStyle): ButtonWidget = ButtonWidget().apply {
        lp {
            weight(1f)
            heightMode(SizeMode.MATCH_PARENT)
        }

        background = actionBackground(false)

        onClick {
            MisakaNetworkClient.send(SetMisakaWanderStylePacket(data.entityUuid(), style.ordinal))
        }

        actionLabel(wanderStyleName(style))
    }

    override fun setWanderAnchor() {
        MisakaNetworkClient.send(SetMisakaWanderAnchorPacket(data.entityUuid()))
    }

    private fun ButtonWidget.actionLabel(value: String) = text(value, "label") {
        lp {
            matchParent()
            gravity(Gravity.CENTER)
        }

        gravity = Gravity.CENTER
        textSize = 8f * 0.75f
    }

    override fun textActionButton(
        text: String,
        bindLabel: (TextWidget) -> Unit,
        onClick: () -> Unit
    ): ButtonWidget = ButtonWidget().apply {
        lp {
            widthMode(SizeMode.MATCH_PARENT)
            height(LIST_ITEM_HEIGHT)
        }

        background = actionBackground(false)
        onClickListener = OnClickListener {
            if (isAbsoluteEnabled()) onClick()
        }

        bindLabel(actionLabel(text))
    }

    override fun actionBackground(selected: Boolean): StateListDrawable = Companion.actionBackground(selected)

    private fun wanderStyleName(style: WanderStyle): String =
        Component.translatable("misaka.wander_style.${style.name.lowercase()}").string

    companion object {
        internal const val PANEL_WIDTH = 280f
        internal const val PANEL_HEIGHT = 248f
        internal const val PANEL_INSET = 10f
        internal const val SPACING_MICRO = 2f
        internal const val SPACING_MINOR = 3f
        internal const val BIND_SPACING_MAJOR = 8f
        internal const val BIND_SPACING_MINOR = 4f
        internal const val INFO_ROW_HEIGHT = 14f
        internal const val LIST_ITEM_HEIGHT = 18f
        internal const val ALLOC_ROW_HEIGHT = 34f
        internal const val SLIDER_HEIGHT = 9f
        internal const val MARKER_WIDTH = 5f
        internal const val INPUT_WIDTH = 22f
        internal const val INPUT_HEIGHT = 10f
        internal const val PCT_WIDTH = 8f
        internal const val COL_SERIAL = 36f
        internal const val COL_PERCEPTION = 24f
        internal const val COL_MSK = 36f
        internal const val COL_COVERAGE = 40f
        internal const val COL_STATUS = 28f
        internal const val SCROLLBAR_WIDTH = 5f
        internal const val ROW_PLANE = 0x28000000

        internal const val ACTION_RESTING_PLANE = 0x33FFFFFF
        internal const val HOVER_PLANE = 0x40FFFFFF
        internal const val SELECTED_PLANE = 0x50FFFFFF

        fun actionBackground(selected: Boolean): StateListDrawable {
            val resting = ColorDrawable(if (selected) SELECTED_PLANE else ACTION_RESTING_PLANE)
            val hovered = ColorDrawable(HOVER_PLANE)
            return StateListDrawable().apply {
                setDefault(resting)
                addState(Widget.HOVERED, hovered)
                addState(Widget.FOCUSED, hovered)
                addState(Widget.PRESSED, ColorDrawable(SELECTED_PLANE))
                addState(Widget.SELECTED, ColorDrawable(SELECTED_PLANE))
            }
        }

        internal const val LIST_ROW_FILL = 0xFFFFFFFF.toInt()
        internal const val PRIMARY_FOREGROUND = 0xFFFFFFFF.toInt()
        internal const val SLIDER_TRACK = 0x40FFFFFF
        internal const val ACCENT_CAPACITY = 0xFFFF6C00.toInt()
        internal const val ACCENT_WARNING = 0xFFFF6C00.toInt()
    }
}
