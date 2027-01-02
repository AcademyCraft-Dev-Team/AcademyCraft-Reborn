package org.academy.internal.client.gui.screen

import net.minecraft.network.chat.Component
import org.academy.api.client.gui.dsl.add
import org.academy.api.client.gui.dsl.fill
import org.academy.api.client.gui.dsl.lp
import org.academy.api.client.gui.dsl.text
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.widget.LinearLayoutWidget
import org.academy.api.client.gui.widget.ScrollBarWidget
import org.academy.api.client.gui.widget.ScrollPanelWidget
import org.academy.internal.common.network.misaka.RequestMisakaPanelPacket
import org.academy.internal.common.network.misaka.SetMisakaAbilityPacket
import org.academy.internal.common.world.entity.misaka.MisakaPersonality
import org.academy.internal.common.world.entity.misaka.MobRelation
import org.academy.internal.common.world.entity.misaka.WanderStyle
import org.misaka.MisakaNetworkClient

internal object MisakaPanelMainPage {
    fun build(host: MisakaPanelHost): LinearLayoutWidget {
        val page = LinearLayoutWidget().apply {
            lp {
                matchParent()
            }

            orientation = Orientation.VERTICAL
            spacing = MisakaNetworkPanelScreen.SPACING_MINOR
        }

        page.text(host.screenTitle, "title") {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(10f)
                gravity(Gravity.CENTER)
            }

            gravity = Gravity.CENTER
        }

        page.fill(MisakaNetworkPanelScreen.PRIMARY_FOREGROUND, "title_rule") {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                height(1f)
                marginTop(1f)
                marginBottom(1f)
            }

            alpha = 0.8f
        }

        val listHost = LinearLayoutWidget().apply {
            lp {
                weight(1f)
                widthMode(SizeMode.MATCH_PARENT)
                height(0f)
            }

            orientation = Orientation.HORIZONTAL
            spacing = MisakaNetworkPanelScreen.SPACING_MINOR
        }
        page.add("body_host", listHost)

        val scrollPanel = ScrollPanelWidget(Orientation.VERTICAL).apply {
            lp {
                weight(1f)
                width(0f)
                heightMode(SizeMode.MATCH_PARENT)
            }
        }
        listHost.add("scroll_panel", scrollPanel)
        listHost.add("scroll_bar", ScrollBarWidget(scrollPanel, Orientation.VERTICAL).apply {
            lp {
                width(MisakaNetworkPanelScreen.SCROLLBAR_WIDTH)
                heightMode(SizeMode.MATCH_PARENT)
            }
        })

        val body = LinearLayoutWidget().apply {
            lp {
                widthMode(SizeMode.MATCH_PARENT)
                heightMode(SizeMode.WRAP_CONTENT)
            }

            orientation = Orientation.VERTICAL
            spacing = MisakaNetworkPanelScreen.SPACING_MINOR
        }
        scrollPanel.setContent(body)

        body.add(
            "serial",
            host.infoRow(
                Component.translatable("screen.academy.misaka_serial_label").string,
                Component.translatable("screen.academy.misaka_serial_value", host.data.serial()).string
            )
        )
        if (host.data.incapacitated()) {
            body.add(
                "incapacitated",
                host.statusLine(
                    Component.translatable("screen.academy.misaka_incapacitated_badge").string,
                    MisakaNetworkPanelScreen.ACCENT_WARNING
                )
            )
        }
        if (host.data.reconstructionWork()) {
            body.add(
                "badge",
                host.statusLine(
                    Component.translatable("screen.academy.misaka_reconstruction_badge").string,
                    MisakaNetworkPanelScreen.ACCENT_CAPACITY
                )
            )
        }
        val detailed = host.data.relation() >= MobRelation.DEFAULT.ordinal
        val withheld = Component.translatable("screen.academy.misaka_value_withheld").string
        body.add(
            "perception",
            host.infoRow(
                Component.translatable("screen.academy.misaka_perception_label").string,
                if (detailed) host.data.perception().toString() else withheld
            )
        )
        body.add(
            "msk",
            host.infoRow(
                Component.translatable("screen.academy.misaka_msk_label").string,
                if (detailed) {
                    Component.translatable(
                        "screen.academy.misaka_msk_value",
                        "%.1f".format(host.data.msk())
                    ).string
                } else {
                    withheld
                }
            )
        )
        body.add(
            "personality",
            host.infoRow(
                Component.translatable("screen.academy.misaka_personality_label").string,
                personalityName(host)
            )
        )
        body.add(
            "node",
            host.infoRow(
                Component.translatable("screen.academy.misaka_node_label").string,
                host.data.currentNodeName().ifEmpty {

                    if (host.data.networkBound()) {
                        Component.translatable("screen.academy.misaka_node_protected").string
                    } else {
                        Component.translatable("screen.academy.misaka_node_none").string
                    }
                }
            )
        )
        body.add(
            "relation",
            host.infoRow(
                Component.translatable("screen.academy.misaka_relation_label").string,
                relationName(host)
            )
        )
        if (host.data.reconstructionBlocked()) {
            body.add(
                "reconstruction",
                host.statusLine(
                    Component.translatable("screen.academy.misaka_reconstruction_blocked").string,
                    MisakaNetworkPanelScreen.ACCENT_WARNING
                )
            )
        }

        val readOnly = !detailed
        val ability = host.data.ability()
        if (detailed && ability.level() > 0) {
            body.add("ability_rule", host.sectionRule())
            body.add(
                "ability_title", host.sectionLabel(
                    Component.translatable("screen.academy.misaka_ability", ability.level()).string
                )
            )
            body.add(
                "ability_cp", host.infoRow(
                    "CP",
                    "%.0f / %.0f".format(ability.availableCp(), ability.capacity())
                )
            )
            if (!ability.active()) body.add(
                "ability_inactive", host.statusLine(
                    Component.translatable("screen.academy.misaka_ability_inactive").string,
                    MisakaNetworkPanelScreen.ACCENT_WARNING
                )
            )
            for (skill in ability.skills()) {
                val name = Component.translatable("skill.${skill.id().namespace}.${skill.id().path}").string
                val state = when {
                    !skill.enabled() -> Component.translatable("screen.academy.misaka_skill_disabled").string
                    skill.running() -> Component.translatable("screen.academy.misaka_skill_running").string
                    skill.cooldown() > 0 -> Component.translatable(
                        "screen.academy.misaka_skill_cooldown",
                        (skill.cooldown() + 19) / 20
                    ).string

                    else -> Component.translatable("screen.academy.misaka_skill_ready").string
                }
                if (host.data.privilege()) {
                    body.add("ability_${skill.id().path}", host.textActionButton("$name · $state") {
                        MisakaNetworkClient.send(
                            SetMisakaAbilityPacket(
                                host.data.entityUuid(), skill.id().toString(), !skill.enabled()
                            )
                        )
                    })
                } else body.add("ability_${skill.id().path}", host.infoRow(name, state))
            }
            body.add(
                "ability_refresh", host.textActionButton(
                    Component.translatable("screen.academy.misaka_ability_refresh").string
                ) {
                    MisakaNetworkClient.send(
                        RequestMisakaPanelPacket(host.data.entityUuid())
                    )
                })
        }
        if (readOnly) {
            body.add(
                "locked",
                host.statusLine(lockedReason(host), MisakaNetworkPanelScreen.ACCENT_WARNING)
            )
        }

        if (!readOnly && host.data.privilege()) {
            body.add("section_rule_wander", host.sectionRule())
            body.add(
                "wander_label",
                host.sectionLabel(Component.translatable("screen.academy.misaka_wander_style").string)
            )
            val wanderRow = LinearLayoutWidget().apply {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(MisakaNetworkPanelScreen.LIST_ITEM_HEIGHT)
                }

                orientation = Orientation.HORIZONTAL
                spacing = MisakaNetworkPanelScreen.SPACING_MINOR
            }
            body.add("wander_row", wanderRow)
            wanderRow.add("waiting", host.styleButton(WanderStyle.WAITING))
            wanderRow.add("free", host.styleButton(WanderStyle.FREE_MOVE))
            wanderRow.add("follow", host.styleButton(WanderStyle.FOLLOW))
            body.add(
                "wander_anchor",
                host.textActionButton(
                    Component.translatable("screen.academy.misaka_wander_anchor").string
                ) { host.setWanderAnchor() }
            )
        }

        if (!readOnly && host.data.reconstructionWork() && host.data.privilege() && host.data.networkBound()) {
            body.add("section_rule_manage", host.sectionRule())
            body.add("manage_entry", host.manageMenuEntry())
        }

        val unbound = !host.data.networkBound()
        val canBind = !readOnly && if (unbound) true else host.data.privilege()
        if (canBind && (host.data.availableNodes().isNotEmpty() || !unbound)) {
            body.add("section_rule_nodes", host.sectionRule())
            body.add("bind_entry", host.bindMenuEntry())
        }

        body.add("section_rule_close", host.sectionRule())
        body.add(
            "close", host.textActionButton(
                Component.translatable("screen.academy.misaka_close").string
            ) { host.onClose() })
        return page
    }

    private fun personalityName(host: MisakaPanelHost): String {
        val values = MisakaPersonality.entries
        val index = host.data.personality()
        if (index !in values.indices) {
            return Component.translatable("screen.academy.misaka_unknown").string
        }
        return Component.translatable("misaka.personality.${values[index].serializedName}").string
    }

    private fun relationName(host: MisakaPanelHost): String {
        val values = MobRelation.entries
        val index = host.data.relation()
        if (index !in values.indices) {
            return Component.translatable("screen.academy.misaka_unknown").string
        }
        return Component.translatable("misaka.relation.${values[index].name.lowercase()}").string
    }

    private fun lockedReason(host: MisakaPanelHost): String {
        val values = MobRelation.entries
        val index = host.data.relation()
        val key = when {
            index !in values.indices -> "screen.academy.misaka_locked_indifferent"
            values[index] == MobRelation.DEADLY_ENEMY -> "screen.academy.misaka_locked_deadly"
            values[index] == MobRelation.HOSTILE -> "screen.academy.misaka_locked_hostile"
            else -> "screen.academy.misaka_locked_indifferent"
        }
        return Component.translatable(key).string
    }
}
