package org.academy.internal.client.gui.screen

import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.event.OnClickListener
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.widget.*
import org.academy.internal.common.world.inventory.AerospaceSignalCabinMenu
import org.academy.internal.common.world.level.block.entity.AerospaceSignalCabinBlockEntity
import org.academy.internal.common.world.level.block.entity.AerospaceSignalCabinBlockEntity.ManagedSatRow
import org.academy.internal.common.world.level.block.entity.AerospaceSignalCabinBlockEntity.RetargetNetRow
import org.academy.internal.server.misaka.MisakaNetworkLasers.LaserRow

internal class AerospaceCabinOpsUi(
    private val host: Host
) {
    interface Host {
        val blockEntity: AerospaceSignalCabinBlockEntity
        val cabinMenu: AerospaceSignalCabinMenu
        val client: Minecraft
        fun createActionButton(labelKey: String, buttonId: Int): ButtonWidget
        fun createLocalActionButton(labelKey: String, onClick: () -> Unit): ButtonWidget
    }

    private lateinit var labelCount: TextWidget
    private lateinit var labelTitle: TextWidget
    private lateinit var labelBody: TextWidget
    private lateinit var labelFeedback: TextWidget
    private lateinit var labelNetwork: TextWidget
    private lateinit var labelLaser: TextWidget
    private lateinit var labelNetworkPick: TextWidget
    private lateinit var labelLaserPick: TextWidget
    private lateinit var labelStrike: TextWidget
    private var satListColumn: LinearLayoutWidget? = null
    private var satListHeader: LinearLayoutWidget? = null
    private var networkListColumn: LinearLayoutWidget? = null
    private var laserListColumn: LinearLayoutWidget? = null
    private var assetPane: FrameLayoutWidget? = null
    private var assetEntryButton: ButtonWidget? = null
    private var assetUi: DeviceAssetUi? = null
    private var viewingAsset = false
    private var lastSatList: List<ManagedSatRow>? = null
    private var lastNetworkList: List<RetargetNetRow>? = null
    private var lastLaserList: List<LaserRow>? = null
    private var lastSatCanView: Boolean? = null
    private var opsListPane: FrameLayoutWidget? = null
    private var opsDetailPane: FrameLayoutWidget? = null
    private var laserPickPane: FrameLayoutWidget? = null
    private var networkPickPane: FrameLayoutWidget? = null
    private var forceConfirmOverlay: FrameLayoutWidget? = null
    private var forceCountdownLabel: TextWidget? = null
    private var lastManageOps: Boolean? = null
    private var forceArmButton: ButtonWidget? = null
    private var forceCancelButton: ButtonWidget? = null
    private var bindDesignatorButton: ButtonWidget? = null
    private var unbindDesignatorButton: ButtonWidget? = null
    private var permMatrixHost: LinearLayoutWidget? = null
    private var lastPermTier: Int? = null
    private var viewingDetail: Boolean = false
    private var viewingLaserPick: Boolean = false
    private var viewingNetworkPick: Boolean = false
    private var pendingDetailRow: ManagedSatRow? = null
    private var forceConfirmOpen: Boolean = false
    private var cachedSatColWidths: SatColWidths? = null

    fun onContainerTick() {
        labelCount.text = opsCountText()
        refreshSatelliteListUi()
        refreshPermTierUi()

        refreshManageOpsUi()
        if (viewingDetail && !viewingLaserPick && !viewingNetworkPick) {
            labelTitle.text = detailTitleText()
            labelBody.text = detailBodyText()
            refreshLaserStatus()
            refreshNetworkStatus()
            labelFeedback.text = opsFeedbackText()
            refreshForceCrashUi()
            refreshStrikeStatusUi()
        }
        if (viewingLaserPick) {
            refreshLaserStatus()
            refreshLaserListUi()
        }
        if (viewingNetworkPick) {
            refreshNetworkStatus()
            refreshNetworkListUi()
        }
    }

    fun createOpsPage(): FrameLayoutWidget = standaloneFrame {
        lp {
            matchParent()
        }

        val asset = DeviceAssetUi(
            devicePos = host.blockEntity.blockPos,
            isOwner = { viewerIsOwner() },
            onClose = { closeAssetPane() }
        )

        opsListPane = add("list", createOpsListPane())

        opsDetailPane = add("detail", createOpsDetailPane())

        laserPickPane = add("pick_laser", createLaserPickPane())

        networkPickPane = add("pick_network", createNetworkPickPane())

        assetUi = asset
        assetPane = add("asset", asset.build())

        forceConfirmOverlay = add("force_confirm", createForceCrashConfirmOverlay())

        showOpsLayer(opsListPane)
        refreshSatelliteListUi(force = true)
        refreshManageOpsUi()
    }

    fun createForceCrashConfirmOverlay(): FrameLayoutWidget = MisakaMachineUi.confirmationOverlay(
        key = "gui.academy.aerospace_signal_cabin.ops_force_crash_confirm",
        panelWidth = 160f,
        panelHeight = 96f,
        dismiss = { closeForceCrashConfirm() }
    ) {
        closeForceCrashConfirm()
        host.client.gameMode?.handleInventoryButtonClick(
            host.cabinMenu.containerId,
            AerospaceSignalCabinMenu.BUTTON_FORCE_CRASH
        )
    }

    private fun createOpsListPane(): FrameLayoutWidget = standaloneFrame {
        lp {
            matchParent()
        }

        blendQuad("back") {
            lp {
                matchParent()
            }

            alpha = 0.5f
        }

        column(spacing = 2f) {
            lp {
                matchParent()
                gravity(Gravity.TOP)
                margin(6f)
            }

            row("title", spacing = 4f) {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(12f)
                }

                text(Component.translatable("gui.academy.aerospace_signal_cabin.ops_list_title").string, "title") {
                    lp {
                        weight(1f)
                        height(12f)
                        gravity(Gravity.CENTER_VERTICAL)
                    }

                    gravity = Gravity.CENTER_VERTICAL
                    textSize = 8f * SCALE_TITLE
                }

                assetEntryButton = add("asset_entry", host.createLocalActionButton("gui.academy.device_asset.entry") {
                    openAssetPane()
                }) {
                    lp {
                        size(44f, 12f)
                    }

                    val owner = viewerIsOwner()
                    visibility = if (owner) Widget.Visibility.VISIBLE else Widget.Visibility.GONE
                    isEnabled = owner
                }
            }

            permMatrixHost = column("perm_tiers", spacing = 1f) {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(54f)
                }
            }

            text(Component.translatable("gui.academy.aerospace_signal_cabin.ops_list_hint").string, "list_hint") {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(12f)
                }

                textSize = 8f * SCALE_SECTION
                alpha = 0.72f
            }

            labelCount = text(opsCountText(), "count") {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(10f)
                }

                textSize = 8f * SCALE_BODY
            }

            satListHeader = add(
                "header", satelliteColumnsRow(
                    Component.translatable("gui.academy.aerospace_signal_cabin.ops_sat_col_index").string,
                    Component.translatable("gui.academy.aerospace_signal_cabin.ops_sat_col_dim").string,
                    Component.translatable("gui.academy.aerospace_signal_cabin.ops_sat_col_phase").string,
                    Component.translatable("gui.academy.aerospace_signal_cabin.ops_sat_col_power").string,
                    Component.translatable("gui.academy.aerospace_signal_cabin.ops_sat_col_kind").string,
                    Component.translatable("gui.academy.aerospace_signal_cabin.ops_sat_col_id").string,
                    header = true
                )
            ) {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(11f)
                    marginTop(2f)
                }
            }

            scrollPanel(name = "sat_list") {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(SAT_LIST_VIEWPORT_HEIGHT)
                    marginTop(2f)
                }

                satListColumn = column("content", spacing = 2f) {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        heightMode(SizeMode.WRAP_CONTENT)
                    }
                }
            }
        }

        lastPermTier = null
        refreshPermTierUi()
    }

    private fun LinearLayoutWidget.topBar(titleText: String, onBack: () -> Unit): TextWidget {
        lateinit var label: TextWidget

        row("bar_top", spacing = 4f) {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(14f)
            }

            add("button_back", host.createLocalActionButton("gui.academy.aerospace_signal_cabin.ops_back", onBack)) {
                lp {
                    size(44f, 14f)
                }
            }

            label = text(titleText, "title") {
                lp {
                    weight(1f)
                    height(12f)
                    gravity(Gravity.CENTER_VERTICAL)
                }

                gravity = Gravity.CENTER_VERTICAL
                textSize = 8f * SCALE_TITLE
                alpha = 0.95f
            }
        }

        return label
    }

    private fun LinearLayoutWidget.status(name: String, value: String, opacity: Float) = text(value, name) {
        lp {
            widthMode(SizeMode.MATCH_PARENT)
            height(10f)
        }

        textSize = 8f * SCALE_BODY
        alpha = opacity
    }

    private fun createOpsDetailPane(): FrameLayoutWidget = standaloneFrame {
        lp {
            matchParent()
        }

        blendQuad("back") {
            lp {
                matchParent()
            }

            alpha = 0.5f
        }

        scrollPanel(name = "scroll_body") {
            lp {
                matchParent()
                margin(6f)
            }

            column("content", spacing = DETAIL_SPACING) {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    heightMode(SizeMode.WRAP_CONTENT)
                }

                labelTitle = topBar(detailTitleText()) { closeOpsDetail() }

                labelBody = status("status", detailBodyText(), 0.88f)

                labelLaser = status("status_laser", detailLaserText(), 0.82f)

                labelNetwork = status("status_network", detailNetworkText(), 0.82f)

                forceCountdownLabel = status("countdown_force", "", 0.9f).apply {
                    visibility = Widget.Visibility.GONE
                }

                row("actions_force", spacing = 4f) {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        height(14f)
                    }

                    forceArmButton = add(
                        "force_crash", host.createLocalActionButton(
                            "gui.academy.aerospace_signal_cabin.ops_force_crash"
                        ) { openForceCrashConfirm() }) {
                        lp {
                            size(72f, 14f)
                        }
                    }

                    forceCancelButton = add(
                        "force_crash_cancel", host.createActionButton(
                            "gui.academy.aerospace_signal_cabin.ops_force_crash_cancel",
                            AerospaceSignalCabinMenu.BUTTON_CANCEL_FORCE_CRASH
                        )
                    ) {
                        lp {
                            size(72f, 14f)
                        }

                        visibility = Widget.Visibility.GONE
                        isEnabled = false
                    }
                }

                labelStrike = status("status_strike", "", 0.88f)

                row("actions_designator", spacing = 4f) {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        height(14f)
                    }

                    bindDesignatorButton = add(
                        "bind_designator", host.createActionButton(
                            "gui.academy.aerospace_signal_cabin.ops_bind_designator",
                            AerospaceSignalCabinMenu.BUTTON_BIND_DESIGNATOR
                        )
                    ) {
                        lp {
                            size(72f, 14f)
                        }
                    }

                    unbindDesignatorButton = add(
                        "unbind_designator", host.createActionButton(
                            "gui.academy.aerospace_signal_cabin.ops_unbind_designator",
                            AerospaceSignalCabinMenu.BUTTON_UNBIND_DESIGNATOR
                        )
                    ) {
                        lp {
                            size(72f, 14f)
                        }
                    }
                }

                labelFeedback = status("feedback", opsFeedbackText(), 0.78f)

                row("menus_pick", spacing = 4f) {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        height(14f)
                        marginTop(2f)
                    }

                    add(
                        "open_laser", host.createLocalActionButton(
                            "gui.academy.aerospace_signal_cabin.ops_menu_rebind_laser", ::openLaserPick
                        )
                    ) {
                        lp {
                            weight(1f)
                            size(0f, 14f)
                        }
                    }

                    add(
                        "open_network", host.createLocalActionButton(
                            "gui.academy.aerospace_signal_cabin.ops_menu_retarget_net", ::openNetworkPick
                        )
                    ) {
                        lp {
                            weight(1f)
                            size(0f, 14f)
                        }
                    }
                }
            }
        }
    }

    private fun createLaserPickPane() = createOpsPickPane(
        titleKey = "gui.academy.aerospace_signal_cabin.ops_laser_pick",
        statusText = detailLaserText(),
        onBack = ::closeLaserPick
    ) { status, rows ->
        labelLaserPick = status
        laserListColumn = rows
    }

    private fun createNetworkPickPane() = createOpsPickPane(
        titleKey = "gui.academy.aerospace_signal_cabin.ops_network_pick",
        statusText = detailNetworkText(),
        onBack = ::closeNetworkPick
    ) { status, rows ->
        labelNetworkPick = status
        networkListColumn = rows
    }

    private fun createOpsPickPane(
        titleKey: String,
        statusText: String,
        onBack: () -> Unit,
        bind: (TextWidget, LinearLayoutWidget) -> Unit
    ): FrameLayoutWidget = standaloneFrame {
        lp {
            matchParent()
        }

        lateinit var labelStatus: TextWidget
        lateinit var rows: LinearLayoutWidget

        blendQuad("back") {
            lp {
                matchParent()
            }

            alpha = 0.5f
        }

        column(spacing = DETAIL_SPACING) {
            lp {
                matchParent()
                margin(6f)
            }

            topBar(Component.translatable(titleKey).string, onBack)

            labelStatus = status("status", statusText, 0.82f)

            frame("list") {
                lp {
                    weight(1f)
                    widthMode(SizeMode.MATCH_PARENT)
                    height(0f)
                    marginTop(2f)
                }

                blendQuad("frame") {
                    lp {
                        matchParent()
                    }

                    alpha = 0.22f
                }

                scrollPanel {
                    lp {
                        matchParent()
                        margin(2f)
                    }

                    rows = column("content", spacing = 1f) {
                        lp {
                            widthMode(SizeMode.MATCH_PARENT)
                            heightMode(SizeMode.WRAP_CONTENT)
                        }
                    }
                }
            }
        }

        bind(labelStatus, rows)
    }

    private fun refreshLaserStatus() {
        val value = detailLaserText()
        labelLaser.text = value
        labelLaserPick.text = value
    }

    private fun refreshNetworkStatus() {
        val value = detailNetworkText()
        labelNetwork.text = value
        labelNetworkPick.text = value
    }

    fun openOpsDetail(row: ManagedSatRow) {
        if (!viewerCanViewDetail()) {
            return
        }
        pendingDetailRow = row
        host.client.gameMode?.handleInventoryButtonClick(
            host.cabinMenu.containerId,
            AerospaceSignalCabinMenu.BUTTON_SELECT_SAT_BASE + row.index
        )
        viewingDetail = true
        viewingLaserPick = false
        viewingNetworkPick = false
        viewingAsset = false
        forceConfirmOpen = false
        showOpsLayer(opsDetailPane)
        labelTitle.text = detailTitleText()
        labelBody.text = detailBodyText()
        refreshLaserStatus()
        refreshNetworkStatus()
        labelFeedback.text = opsFeedbackText()
        refreshForceCrashUi()
        refreshStrikeStatusUi()
    }

    fun closeOpsDetail(immediate: Boolean = false) {
        pendingDetailRow = null
        viewingLaserPick = false
        viewingNetworkPick = false
        closeForceCrashConfirm(immediate = true)
        if (viewingAsset) {
            closeAssetPane(immediate = true)
            return
        }
        viewingDetail = false
        showOpsLayer(opsListPane)
    }

    fun openLaserPick() {
        if (!viewerCanViewDetail()) {
            return
        }
        viewingLaserPick = true
        viewingNetworkPick = false
        forceConfirmOpen = false
        showOpsLayer(laserPickPane)
        refreshLaserStatus()
        refreshLaserListUi(force = true)
    }

    fun closeLaserPick() {
        viewingLaserPick = false
        showOpsLayer(opsDetailPane)
    }

    fun openNetworkPick() {
        if (!viewerCanViewDetail()) {
            return
        }
        viewingNetworkPick = true
        viewingLaserPick = false
        forceConfirmOpen = false
        showOpsLayer(networkPickPane)
        refreshNetworkStatus()
        refreshNetworkListUi(force = true)
    }

    fun closeNetworkPick() {
        viewingNetworkPick = false
        showOpsLayer(opsDetailPane)
    }

    fun openForceCrashConfirm() {
        if (!host.cabinMenu.viewerCanManageOps()) {
            return
        }
        val overlay = forceConfirmOverlay ?: return
        forceConfirmOpen = true
        overlay.cancelAnimations()
        overlay.visibility = Widget.Visibility.VISIBLE
        overlay.isEnabled = true
        overlay.alpha = 1f
        overlay.translationY = 0f
    }

    fun closeForceCrashConfirm(immediate: Boolean = false) {
        val overlay = forceConfirmOverlay ?: return
        forceConfirmOpen = false
        overlay.cancelAnimations()
        overlay.visibility = Widget.Visibility.GONE
        overlay.isEnabled = false
        overlay.alpha = 0f
        overlay.translationY = 0f
    }

    fun openAssetPane() {
        if (!viewerIsOwner()) {
            return
        }
        viewingAsset = true
        viewingDetail = false
        viewingLaserPick = false
        viewingNetworkPick = false
        forceConfirmOpen = false
        assetUi?.refresh(force = true)
        showOpsLayer(assetPane)
    }

    fun closeAssetPane(immediate: Boolean = false) {
        viewingAsset = false
        showOpsLayer(opsListPane)
    }

    private fun showOpsLayer(active: FrameLayoutWidget?) {
        val layers = listOf(
            opsListPane,
            opsDetailPane,
            laserPickPane,
            networkPickPane,
            assetPane,
            forceConfirmOverlay
        )
        for (layer in layers) {
            if (layer == null) continue
            layer.cancelAnimations()
            val interactive = when {
                layer === forceConfirmOverlay -> forceConfirmOpen
                else -> layer === active
            }
            if (interactive) {
                layer.visibility = Widget.Visibility.VISIBLE
                layer.isEnabled = true
                layer.alpha = 1f
            } else {
                layer.visibility = Widget.Visibility.GONE
                layer.isEnabled = false
                layer.alpha = 0f
            }
            layer.translationY = 0f
        }
        active?.requestLayout()
    }

    fun onOpsPageShown() {
        viewingDetail = false
        viewingLaserPick = false
        viewingNetworkPick = false
        viewingAsset = false
        forceConfirmOpen = false
        showOpsLayer(opsListPane)
        refreshSatelliteListUi(force = true)
        refreshManageOpsUi()
        opsListPane?.requestLayout()
    }

    fun refreshManageOpsUi() {
        val manage = host.cabinMenu.viewerCanManageOps()
        bindDesignatorButton?.let {
            it.isEnabled = manage
            it.alpha = if (manage) 1f else 0.45f
        }
        unbindDesignatorButton?.let {
            it.isEnabled = manage
            it.alpha = if (manage) 1f else 0.45f
        }
        if (lastManageOps != manage) {
            lastManageOps = manage

            if (viewingLaserPick) {
                refreshLaserListUi(force = true)
            }
            if (viewingNetworkPick) {
                refreshNetworkListUi(force = true)
            }
        }
        val owner = viewerIsOwner()

        assetEntryButton?.let {
            val target = if (owner) Widget.Visibility.VISIBLE else Widget.Visibility.GONE
            if (it.visibility != target || it.isEnabled != owner) {
                it.visibility = target
                it.isEnabled = owner
            }
        }

        val canView = viewerCanViewDetail()
        if (lastSatCanView != canView) {
            lastSatCanView = canView
            if (!viewingDetail && !viewingAsset) {
                refreshSatelliteListUi(force = true)
            }
        }
        if (!owner && viewingAsset) {
            closeAssetPane(immediate = true)
        }
        if (viewingAsset) {
            assetUi?.refresh()
        }
    }

    private fun viewerIsOwner(): Boolean {
        if (host.cabinMenu.viewerPermissionTier() >= AerospaceSignalCabinMenu.PERM_TIER_OWNER) {
            return true
        }
        val player = host.client.player ?: return false
        return host.blockEntity.isOwner(player)
    }

    private fun viewerCanViewDetail(): Boolean {
        return host.cabinMenu.viewerPermissionTier() >= 1 || viewerIsOwner()
    }

    fun refreshPermTierUi() {
        val hostWidget = permMatrixHost ?: return
        val tier = host.cabinMenu.viewerPermissionTier().coerceIn(0, 3)
        if (lastPermTier == tier && hostWidget.children.isNotEmpty()) {
            return
        }
        lastPermTier = tier
        hostWidget.clearChildren()
        fillPermMatrix(hostWidget, tier)
    }

    fun fillPermMatrix(column: LinearLayoutWidget, currentTier: Int) {
        fun t(key: String): String = Component.translatable(key).string
        val tierW = permTierColWidth()
        column.add(
            "hdr",
            permMatrixColumnsRow(
                action = t("gui.academy.aerospace_signal_cabin.ops_perm_matrix_op"),
                cells = arrayOf(
                    t("gui.academy.aerospace_signal_cabin.ops_perm_tier_none"),
                    t("gui.academy.aerospace_signal_cabin.ops_perm_tier_access"),
                    t("gui.academy.aerospace_signal_cabin.ops_perm_tier_manage"),
                    t("gui.academy.aerospace_signal_cabin.ops_perm_tier_owner")
                ),
                header = true,
                currentTier = currentTier,
                tierWidth = tierW
            )
        )
        val rows = listOf(
            "list" to booleanArrayOf(true, true, true, true),
            "view" to booleanArrayOf(false, true, true, true),
            "ops" to booleanArrayOf(false, false, true, true),
            "owner" to booleanArrayOf(false, false, false, true)
        )
        for ((name, allowed) in rows) {
            column.add(
                name,
                permMatrixColumnsRow(
                    action = t("gui.academy.aerospace_signal_cabin.ops_perm_matrix_$name"),
                    cells = Array(4) { i -> if (allowed[i]) "Y" else "N" },
                    header = false,
                    currentTier = currentTier,
                    tierWidth = tierW
                )
            )
        }
    }

    fun permMatrixColumnsRow(
        action: String,
        cells: Array<String>,
        header: Boolean,
        currentTier: Int,
        tierWidth: Float
    ): LinearLayoutWidget {
        val row = LinearLayoutWidget().apply {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(10f)
            }

            orientation = Orientation.HORIZONTAL
            spacing = COL_SPACING
        }

        row.text(action, "action") {
            lp {
                weight(1f)
                height(10f)
                gravity(Gravity.CENTER_VERTICAL)
            }

            gravity = Gravity.CENTER_VERTICAL

            textSize = LIST_FONT_SIZE
            alpha = if (header) 0.62f else 0.88f
        }
        for (i in 0 until 4) {
            val active = i == currentTier
            row.text(cells[i], "t$i") {
                lp {
                    width(tierWidth)
                    height(10f)
                    gravity(Gravity.CENTER_VERTICAL)
                }

                gravity = Gravity.CENTER_VERTICAL

                textSize = LIST_FONT_SIZE
                alpha = when {
                    header && active -> 1f
                    header -> 0.62f
                    active -> 1f
                    else -> 0.78f
                }
            }
        }
        return row
    }

    fun permTierColWidth(): Float {
        fun need(sample: String): Float =
            kotlin.math.ceil(
                TextWidget.getTextWidth(sample, LIST_FONT_SIZE).toDouble()
            ).toFloat() + COL_PAD

        var max = need("Y")
        max = maxOf(max, need("N"))
        for (key in arrayOf(
            "gui.academy.aerospace_signal_cabin.ops_perm_tier_none",
            "gui.academy.aerospace_signal_cabin.ops_perm_tier_access",
            "gui.academy.aerospace_signal_cabin.ops_perm_tier_manage",
            "gui.academy.aerospace_signal_cabin.ops_perm_tier_owner"
        )) {
            max = maxOf(max, need(Component.translatable(key).string))
        }
        return max
    }

    fun refreshForceCrashUi() {
        val row = selectedSatRow()
        val manage = host.cabinMenu.viewerCanManageOps()
        val armed = row != null && row.forceCrashTicks > 0 && row.phase != "CRASHING"
        val canArm = manage && row != null && row.phase != "CRASHING" && row.forceCrashTicks <= 0
        val remainingSec = if (row != null && row.forceCrashTicks > 0) {
            (row.forceCrashTicks + 19) / 20
        } else {
            0
        }
        forceCountdownLabel?.apply {
            text = if (armed) {
                Component.translatable(
                    "gui.academy.aerospace_signal_cabin.ops_force_crash_countdown",
                    remainingSec
                ).string
            } else {
                ""
            }
            visibility = if (armed) Widget.Visibility.VISIBLE else Widget.Visibility.GONE
        }
        forceArmButton?.let {
            it.visibility = if (canArm) Widget.Visibility.VISIBLE else Widget.Visibility.GONE
            it.isEnabled = canArm
            it.alpha = if (canArm) 1f else 0.35f
        }
        forceCancelButton?.let {
            val show = manage && armed
            it.visibility = if (show) Widget.Visibility.VISIBLE else Widget.Visibility.GONE
            it.isEnabled = show
        }
        if (armed && forceConfirmOpen) {
            closeForceCrashConfirm(immediate = true)
        }
        if (!manage) {
            val key = host.blockEntity.opsFeedbackKey
            if (key.isEmpty() && host.cabinMenu.viewerPermissionTier() < 2) {
                labelFeedback.text =
                    Component.translatable("gui.academy.aerospace_signal_cabin.ops_no_permission").string
            }
        }
    }

    fun refreshStrikeStatusUi() {
        val row = selectedSatRow()
        labelStrike.text = strikeStatusText(row)
    }

    fun strikeStatusText(row: ManagedSatRow?): String {
        if (row == null) {
            return ""
        }
        val mode = row.strikeMode
        if (mode != "IDLE") {
            val modeLabel = when (mode) {
                "APPROACHING" -> Component.translatable("gui.academy.aerospace_signal_cabin.ops_strike_approaching").string
                "FIRING" -> Component.translatable("gui.academy.aerospace_signal_cabin.ops_strike_firing").string
                "RETURNING" -> Component.translatable("gui.academy.aerospace_signal_cabin.ops_strike_returning").string
                else -> mode
            }
            return Component.translatable(
                "gui.academy.aerospace_signal_cabin.ops_strike_active",
                modeLabel
            ).string
        }
        if (row.strikeCooldownTicks > 0) {
            val sec = (row.strikeCooldownTicks + 19) / 20
            return Component.translatable(
                "gui.academy.aerospace_signal_cabin.ops_strike_cooldown",
                sec
            ).string
        }
        return Component.translatable("gui.academy.aerospace_signal_cabin.ops_strike_idle").string
    }

    fun refreshSatelliteListUi(force: Boolean = false) {
        val column = satListColumn ?: return
        val rows = host.blockEntity.managedSatelliteList
        if (!force && rows == lastSatList) {
            return
        }
        lastSatList = rows
        column.clearChildren()
        val hasRows = rows.isNotEmpty()
        satListHeader?.visibility = if (hasRows) Widget.Visibility.VISIBLE else Widget.Visibility.GONE
        if (!hasRows) {
            column.text(Component.translatable("gui.academy.aerospace_signal_cabin.ops_sat_none").string, "empty") {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(16f)
                }

                textSize = 8f * (0.75f)
                alpha = 0.85f
            }
            return
        }
        rows.forEachIndexed { rowIndex, parsed ->
            if (rowIndex >= AerospaceSignalCabinMenu.BUTTON_SELECT_SAT_MAX) {
                return@forEachIndexed
            }
            val power = if (parsed.powered) {
                Component.translatable("gui.academy.aerospace_signal_cabin.ops_list_power_on").string
            } else {
                Component.translatable("gui.academy.aerospace_signal_cabin.ops_list_power_off").string
            }
            val kind = if (parsed.hyper) {
                Component.translatable("gui.academy.aerospace_signal_cabin.ops_list_kind_hyper").string
            } else {
                Component.translatable("gui.academy.aerospace_signal_cabin.ops_list_kind_normal").string
            }
            val columns = satelliteColumnsRow(
                parsed.index.toString(),
                formatDimPathShort(parsed.dimPath),
                phaseLabelShort(parsed.phase),
                power,
                kind,
                parsed.id8.take(ID_DISPLAY_LEN),
                header = false
            )
            val button = ButtonWidget()
            val canView = viewerCanViewDetail()

            button.isEnabled = true
            button.alpha = if (canView) 1f else 0.55f
            button.background = MisakaNetworkPanelScreen.actionBackground(false)
            button.onClickListener = OnClickListener {
                openOpsDetail(parsed)
            }

            button.add("cols", columns.apply {
                lp {
                    matchParent()
                    gravity(Gravity.CENTER_VERTICAL)
                    margin(2f, 0f, 2f, 0f)
                }
            })
            button.lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(16f)
            }

            column.add("sat_${parsed.index}", button)
        }
    }

    fun satelliteColumnsRow(
        index: String,
        dim: String,
        phase: String,
        power: String,
        kind: String,
        id: String,
        header: Boolean
    ): LinearLayoutWidget {
        val cols = satListColWidths()
        val row = LinearLayoutWidget().apply {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(if (header) 11f else 12f)
            }

            orientation = Orientation.HORIZONTAL
            spacing = COL_SPACING
        }

        fun cell(text: String, cellWidth: Float): TextWidget = TextWidget(text).apply {
            lp {
                width(cellWidth)
                height(10f)
                gravity(Gravity.CENTER_VERTICAL)
            }

            gravity = Gravity.CENTER_VERTICAL

            textSize = LIST_FONT_SIZE
            alpha = if (header) 0.62f else 0.92f
        }
        row.add("index", cell(index, cols.index))
        row.add("dim", cell(dim, cols.dim))
        row.add("phase", cell(phase, cols.phase))
        row.add("power", cell(power, cols.power))
        row.add("kind", cell(kind, cols.kind))
        row.add("id", cell(id, cols.id))
        return row
    }

    fun satListColWidths(): SatColWidths {
        cachedSatColWidths?.let { return it }
        fun need(vararg samples: String): Float {
            var max = 0f
            for (sample in samples) {
                max = maxOf(max, TextWidget.getTextWidth(sample, LIST_FONT_SIZE))
            }
            return kotlin.math.ceil(max.toDouble()).toFloat() + COL_PAD
        }

        fun t(key: String): String = Component.translatable(key).string
        val needs = floatArrayOf(
            need(
                t("gui.academy.aerospace_signal_cabin.ops_sat_col_index"),
                AerospaceSignalCabinMenu.BUTTON_SELECT_SAT_MAX.toString()
            ),
            need(
                t("gui.academy.aerospace_signal_cabin.ops_sat_col_dim"),
                t("gui.academy.aerospace_signal_cabin.ops_dim_short_overworld"),
                t("gui.academy.aerospace_signal_cabin.ops_dim_short_nether"),
                t("gui.academy.aerospace_signal_cabin.ops_dim_short_end")
            ),
            need(
                t("gui.academy.aerospace_signal_cabin.ops_sat_col_phase"),
                t("gui.academy.aerospace_signal_cabin.ops_list_phase_orbit"),
                t("gui.academy.aerospace_signal_cabin.ops_list_phase_launch"),
                t("gui.academy.aerospace_signal_cabin.ops_list_phase_crash")
            ),
            need(
                t("gui.academy.aerospace_signal_cabin.ops_sat_col_power"),
                t("gui.academy.aerospace_signal_cabin.ops_list_power_on"),
                t("gui.academy.aerospace_signal_cabin.ops_list_power_off")
            ),
            need(
                t("gui.academy.aerospace_signal_cabin.ops_sat_col_kind"),
                t("gui.academy.aerospace_signal_cabin.ops_list_kind_hyper"),
                t("gui.academy.aerospace_signal_cabin.ops_list_kind_normal")
            ),
            need(
                t("gui.academy.aerospace_signal_cabin.ops_sat_col_id"),
                "f".repeat(ID_DISPLAY_LEN)
            )
        )
        val gaps = COL_SPACING * (needs.size - 1)
        val available = (LIST_ROW_BUDGET - gaps).coerceAtLeast(needs.size.toFloat())
        val widths = allocateByNeed(needs, available)
        val fitted = SatColWidths(
            index = widths[0],
            dim = widths[1],
            phase = widths[2],
            power = widths[3],
            kind = widths[4],
            id = widths[5]
        )
        cachedSatColWidths = fitted
        return fitted
    }

    fun refreshNetworkListUi(force: Boolean = false) {
        val column = networkListColumn ?: return
        val rows = host.blockEntity.retargetNetworkList
        if (!force && rows == lastNetworkList) {
            return
        }
        lastNetworkList = rows
        column.clearChildren()
        if (rows.isEmpty()) {
            column.text(Component.translatable("gui.academy.aerospace_signal_cabin.ops_no_networks").string, "empty") {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(16f)
                }

                textSize = 8f * (0.75f)
                alpha = 0.85f
            }
            return
        }
        rows.forEachIndexed { row, entry ->
            if (row >= AerospaceSignalCabinMenu.BUTTON_RETARGET_NET_MAX) {
                return@forEachIndexed
            }
            val name = entry.displayName
            val current = entry.isCurrentSatNetwork
            val label = if (current) {
                Component.translatable("gui.academy.aerospace_signal_cabin.ops_network_row_current", name).string
            } else {
                Component.translatable("gui.academy.aerospace_signal_cabin.ops_network_row", name).string
            }
            column.add(
                "net_$row",
                createOpsListSelectButton(
                    label = label,
                    buttonId = AerospaceSignalCabinMenu.BUTTON_RETARGET_NET_BASE + row,
                    enabled = host.cabinMenu.viewerCanManageOps() && !current,
                    selected = current
                )
            )
        }
    }

    fun refreshLaserListUi(force: Boolean = false) {
        val column = laserListColumn ?: return
        val rows = host.blockEntity.rebindLaserList
        if (!force && rows == lastLaserList) {
            return
        }
        lastLaserList = rows
        column.clearChildren()
        if (rows.isEmpty()) {
            column.text(Component.translatable("gui.academy.aerospace_signal_cabin.ops_no_lasers").string, "empty") {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(16f)
                }

                textSize = 8f * (0.75f)
                alpha = 0.85f
            }
            return
        }
        rows.forEachIndexed { row, entry ->
            if (row >= AerospaceSignalCabinMenu.BUTTON_REBIND_LASER_MAX) {
                return@forEachIndexed
            }
            val pos = entry.pos
            val coords = "${pos.x},${pos.y},${pos.z}"
            val ready = entry.ready
            val label = if (ready) {
                Component.translatable("gui.academy.aerospace_signal_cabin.ops_laser_row_ready", coords).string
            } else {
                Component.translatable("gui.academy.aerospace_signal_cabin.ops_laser_row_unready", coords).string
            }
            column.add(
                "laser_$row",
                createOpsListSelectButton(
                    label = label,
                    buttonId = AerospaceSignalCabinMenu.BUTTON_REBIND_LASER_BASE + row,
                    enabled = host.cabinMenu.viewerCanManageOps() && ready
                )
            )
        }
    }

    fun selectedSatRow(): ManagedSatRow? {
        val selected = host.blockEntity.selectedSatelliteIndex
        val pending = pendingDetailRow
        val rows = host.blockEntity.managedSatelliteList
        if (pending != null) {
            val synced = rows.firstOrNull { it.index == pending.index }
            if (synced != null) {
                if (selected == pending.index) {
                    pendingDetailRow = null
                }
                return synced
            }
            return pending
        }
        return rows.firstOrNull { it.index == selected }
    }

    fun phaseLabel(phase: String): String {
        return when (phase) {
            "ORBIT" -> Component.translatable("gui.academy.aerospace_signal_cabin.ops_phase_orbit").string
            "LAUNCHING" -> Component.translatable("gui.academy.aerospace_signal_cabin.ops_phase_launch").string
            "CRASHING" -> Component.translatable("gui.academy.aerospace_signal_cabin.ops_phase_crash").string
            else -> phase
        }
    }

    fun phaseLabelShort(phase: String): String {
        return when (phase) {
            "ORBIT" -> Component.translatable("gui.academy.aerospace_signal_cabin.ops_list_phase_orbit").string
            "LAUNCHING" -> Component.translatable("gui.academy.aerospace_signal_cabin.ops_list_phase_launch").string
            "CRASHING" -> Component.translatable("gui.academy.aerospace_signal_cabin.ops_list_phase_crash").string
            else -> phase
        }
    }

    fun formatDimPathShort(path: String): String {
        val key = when (path) {
            "overworld" -> "gui.academy.aerospace_signal_cabin.ops_dim_short_overworld"
            "the_nether" -> "gui.academy.aerospace_signal_cabin.ops_dim_short_nether"
            "the_end" -> "gui.academy.aerospace_signal_cabin.ops_dim_short_end"
            else -> null
        }
        return if (key != null) {
            Component.translatable(key).string
        } else {
            path.take(4)
        }
    }

    fun formatDimPathFull(path: String): String = Companion.formatDimPathFull(path)

    fun opsCountText(): String {
        val total = host.blockEntity.managedSatelliteCount
        return if (total <= 0) {
            Component.translatable("gui.academy.aerospace_signal_cabin.ops_sat_none").string
        } else {
            Component.translatable("gui.academy.aerospace_signal_cabin.ops_sat_count", total).string
        }
    }

    fun detailTitleText(): String {
        val row = selectedSatRow()
        return if (row == null) {
            Component.translatable("gui.academy.aerospace_signal_cabin.ops_detail_missing").string
        } else {
            Component.translatable(
                "gui.academy.aerospace_signal_cabin.ops_detail_title",
                row.index,
                row.id8
            ).string
        }
    }

    fun detailNetworkText(): String {
        val name = host.blockEntity.selectedSatNetworkName
        return if (name.isBlank()) {
            Component.translatable("gui.academy.aerospace_signal_cabin.ops_network_unknown").string
        } else {
            Component.translatable("gui.academy.aerospace_signal_cabin.ops_network_current", name).string
        }
    }

    fun detailLaserText(): String {
        val row = selectedSatRow()
            ?: return Component.translatable("gui.academy.aerospace_signal_cabin.ops_detail_missing").string
        if (row.laserBound && row.powered) {
            if (row.unpoweredTicks > 0) {
                val debtSec = (row.unpoweredTicks + 19) / 20
                return Component.translatable(
                    "gui.academy.aerospace_signal_cabin.ops_laser_recovering",
                    debtSec
                ).string
            }
            return Component.translatable("gui.academy.aerospace_signal_cabin.ops_laser_bound").string
        }
        if (!row.laserBound) {
            val remainingTicks = (row.crashTimeout - row.unpoweredTicks).coerceAtLeast(0)
            val remainingSec = (remainingTicks + 19) / 20
            return Component.translatable(
                "gui.academy.aerospace_signal_cabin.ops_laser_unbound_countdown",
                remainingSec
            ).string
        }

        val remainingTicks = (row.crashTimeout - row.unpoweredTicks).coerceAtLeast(0)
        val remainingSec = (remainingTicks + 19) / 20
        return Component.translatable(
            "gui.academy.aerospace_signal_cabin.ops_laser_unpowered_countdown",
            remainingSec
        ).string
    }

    fun detailBodyText(): String {
        val row = selectedSatRow()
            ?: return Component.translatable("gui.academy.aerospace_signal_cabin.ops_detail_missing").string
        val power = if (row.powered) {
            Component.translatable("gui.academy.aerospace_signal_cabin.ops_power_on").string
        } else {
            Component.translatable("gui.academy.aerospace_signal_cabin.ops_power_off").string
        }
        val kind = if (row.hyper) {
            Component.translatable("gui.academy.aerospace_signal_cabin.ops_kind_hyper").string
        } else {
            Component.translatable("gui.academy.aerospace_signal_cabin.ops_kind_normal").string
        }
        return Component.translatable(
            "gui.academy.aerospace_signal_cabin.ops_detail_body",
            formatDimPathFull(row.dimPath),
            phaseLabel(row.phase),
            power,
            kind
        ).string
    }

    fun opsFeedbackText(): String {
        val key = host.blockEntity.opsFeedbackKey
        return if (key.isEmpty()) {
            Component.translatable("gui.academy.aerospace_signal_cabin.ops_detail_idle").string
        } else {
            Component.translatable(key).string
        }
    }

    fun createOpsListSelectButton(
        label: String,
        buttonId: Int,
        enabled: Boolean = true,
        selected: Boolean = false
    ): ButtonWidget = MisakaMachineUi.menuListSelectButton(
        menu = host.cabinMenu,
        label = label,
        buttonId = buttonId,
        enabled = enabled,
        selected = selected,
        scale = SCALE_SECTION
    )

    companion object {
        const val SCALE_TITLE = 0.8f
        const val SCALE_BODY = 0.75f
        const val SCALE_SECTION = 0.7f
        const val DETAIL_SPACING = 2f
        const val LIST_FONT_SIZE = 7f
        const val COL_SPACING = 3f
        const val COL_PAD = 2f
        const val ID_DISPLAY_LEN = 4

        const val SAT_LIST_VIEWPORT_HEIGHT = 72f

        const val LIST_ROW_BUDGET = 156f

        data class SatColWidths(
            val index: Float,
            val dim: Float,
            val phase: Float,
            val power: Float,
            val kind: Float,
            val id: Float
        )

        fun allocateByNeed(needs: FloatArray, available: Float): FloatArray {
            val sum = needs.sum().coerceAtLeast(0.001f)
            val widths = FloatArray(needs.size)
            var used = 0f
            for (i in needs.indices) {
                widths[i] = kotlin.math.floor((available * needs[i] / sum).toDouble()).toFloat()
                    .coerceAtLeast(1f)
                used += widths[i]
            }
            var rem = available - used
            if (rem == 0f) {
                return widths
            }
            val order = needs.indices.sortedByDescending { needs[it] }
            var step = 0
            while (rem != 0f && step < needs.size * 8) {
                val i = order[step % order.size]
                if (rem > 0f) {
                    widths[i] += 1f
                    rem -= 1f
                } else if (widths[i] > 1f) {
                    widths[i] -= 1f
                    rem += 1f
                }
                step++
            }
            return widths
        }

        fun formatDimPathFull(path: String): String {
            val key = when (path) {
                "overworld" -> "gui.academy.aerospace_signal_cabin.ops_dim_full_overworld"
                "the_nether" -> "gui.academy.aerospace_signal_cabin.ops_dim_full_nether"
                "the_end" -> "gui.academy.aerospace_signal_cabin.ops_dim_full_end"
                else -> null
            }
            return if (key != null) {
                Component.translatable(key).string
            } else {
                path
            }
        }
    }
}
