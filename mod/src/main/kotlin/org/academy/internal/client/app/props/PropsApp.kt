package org.academy.internal.client.app.props

import net.minecraft.client.Minecraft
import net.minecraft.resources.ResourceLocation
import org.academy.api.client.app.App
import org.academy.api.client.gui.drawable.ColorDrawable
import org.academy.api.client.gui.dsl.*
import org.academy.api.client.gui.layout.Gravity
import org.academy.api.client.gui.layout.Orientation
import org.academy.api.client.gui.layout.SizeMode
import org.academy.api.client.gui.widget.*
import org.academy.api.client.hud.terminal.TerminalHud
import org.academy.api.client.render.gpu.FilterMode
import org.academy.api.client.resources.R
import org.academy.api.common.attribute.AbilityFactor
import org.academy.api.common.attribute.PlayerAttributes
import org.academy.api.common.attribute.PropsMath
import org.academy.api.common.util.L10n
import org.academy.internal.common.attribute.PropsPackets
import org.misaka.MisakaNetworkClient
import java.util.*

object PropsApp : App {
    override fun createContext(): WidgetContext {
        PropsClientState.requestSync()
        return Context()
    }

    override fun name(): String = tr("app.academy.props.name")

    override fun icon(): ResourceLocation = PropsIcon.LOCATION

    private class Context : WidgetContext {
        private var displayedStarted = PropsClientState.isStarted()
        private var consoleStatus = ""
        private val root = FrameLayoutWidget().apply {
            lp {
                matchParent()
            }

            setFrameUpdate {
                val started = PropsClientState.isStarted()
                if (displayedStarted != started) {
                    displayedStarted = started
                    rebuild()
                }
                true
            }
        }

        init {
            rebuild()
        }

        override fun get(): Widget = root

        private fun rebuild() {
            root.apply {
                clearChildren()

                add("content", if (displayedStarted) createDashboard() else createConsole())
            }
        }

        private fun createBaseLayout(): LinearLayoutWidget = LinearLayoutWidget().apply {
            lp {
                matchParent()
            }

            orientation = Orientation.VERTICAL
            spacing = 1f
            add("top_bar", createTopBar())
            fill(0xBFFFFFFF.toInt(), "separator") {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(1f)
                    padding(2f, 0f)
                }
            }
        }

        private fun createDashboard(): LinearLayoutWidget = createBaseLayout().apply {
            add("main", LinearLayoutWidget().apply {
                lp {
                    weight(1f)
                    widthMode(SizeMode.MATCH_PARENT)
                    padding(5f, 4f)
                }

                orientation = Orientation.HORIZONTAL
                spacing = 4f
                add("overview", LinearLayoutWidget().apply {
                    lp {
                        weight(1f)
                        heightMode(SizeMode.MATCH_PARENT)
                    }

                    orientation = Orientation.VERTICAL
                    add("chart", RadarChartWidget().apply {
                        lp {
                            weight(1f)
                            widthMode(SizeMode.MATCH_PARENT)
                        }
                    })

                    add("footer", dynamicLabel { footerText() }.apply {
                        lp {
                            widthMode(SizeMode.MATCH_PARENT)
                            height(22f)
                            gravity(Gravity.CENTER)
                        }

                        scaleX = 0.68f
                        scaleY = 0.68f
                    })
                })

                add("rows", LinearLayoutWidget().apply {
                    lp {
                        width(178f)
                        heightMode(SizeMode.MATCH_PARENT)
                    }

                    orientation = Orientation.VERTICAL
                    spacing = 2f
                    AbilityFactor.entries
                        .forEach { factor -> add(factor.name.lowercase(), createFactorRow(factor)) }
                })
            })

            add("warning", dynamicLabel {
                if (PropsClientState.isLocked(AbilityFactor.NEURAL_ACTIVITY)) tr("app.academy.props.neural_lock_warning") else ""
            }.apply {
                lp {
                    widthMode(SizeMode.MATCH_PARENT)
                    height(9f)
                    gravity(Gravity.CENTER)
                }

                scaleX = 0.68f
                scaleY = 0.68f
            })
        }

        private fun createConsole(): LinearLayoutWidget = createBaseLayout().apply {
            add("console", LinearLayoutWidget().apply {
                lp {
                    weight(1f)
                    widthMode(SizeMode.MATCH_PARENT)
                    padding(18f, 16f)
                }

                orientation = Orientation.VERTICAL
                spacing = 5f
                text(tr("app.academy.props.console.heading"), "heading") {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        height(18f)
                        gravity(Gravity.CENTER_LEFT)
                    }

                    scaleX = 1.15f
                    scaleY = 1.15f
                    gravity = Gravity.CENTER_LEFT
                }

                text(tr("app.academy.props.console.description"), "description") {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        height(24f)
                        gravity(Gravity.CENTER_LEFT)
                    }

                    scaleX = 0.78f
                    scaleY = 0.78f
                    gravity = Gravity.CENTER_LEFT
                }

                add("prompt", LinearLayoutWidget().apply {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        height(18f)
                    }

                    orientation = Orientation.HORIZONTAL
                    spacing = 3f
                    text(">", "marker") {
                        lp {
                            width(8f)
                            heightMode(SizeMode.MATCH_PARENT)
                            gravity(Gravity.CENTER)
                        }

                        gravity = Gravity.CENTER
                    }

                    textBox(16, "input") {
                        lp {
                            weight(1f)
                            heightMode(SizeMode.MATCH_PARENT)
                            padding(4f, 1f)
                        }

                        background = ColorDrawable(0x28000000)
                        setClearWhenEnter(true)
                        setWhenEnter { command ->
                            if (command.trim().equals("start", ignoreCase = true)) {
                                consoleStatus = tr("app.academy.props.console.starting")
                                MisakaNetworkClient.send(PropsPackets.StartPacket.INSTANCE)
                            } else {
                                consoleStatus = tr("app.academy.props.console.invalid")
                            }
                        }
                    }
                })

                add("status", dynamicLabel { consoleStatus }.apply {
                    lp {
                        widthMode(SizeMode.MATCH_PARENT)
                        height(12f)
                        gravity(Gravity.CENTER_LEFT)
                    }

                    scaleX = 0.72f
                    scaleY = 0.72f
                })
            })
        }

        private fun createTopBar(): LinearLayoutWidget = LinearLayoutWidget().apply {
            lp {
                sizeMode(SizeMode.MATCH_PARENT, SizeMode.WRAP_CONTENT)
            }

            orientation = Orientation.HORIZONTAL
            button("back") {
                lp {
                    margin(2f, 2f, 2f, 0f)
                    size(16f, 16f)
                }

                onClickListener = { TerminalHud.INSTANCE.closeApp() }
                image(R.textures.gui.icon.arrow, "arrow") {
                    lp {
                        matchParent()
                    }

                    setSampler(FilterMode.LINEAR, false)
                }
            }

            text(tr("app.academy.props.title"), "title") {
                lp {
                    weight(1f)
                    height(0f)
                    gravity(Gravity.CENTER)
                }

                gravity = Gravity.CENTER
                gravity = Gravity.CENTER
            }
        }

        private fun createFactorRow(factor: AbilityFactor): FrameLayoutWidget = FrameLayoutWidget().apply {
            lp {
                weight(1f)
                widthMode(SizeMode.MATCH_PARENT)
            }

            background = ColorDrawable(0x28000000)
            add("line", LinearLayoutWidget().apply {
                lp {
                    matchParent()
                    padding(4f, 2f)
                }

                orientation = Orientation.HORIZONTAL
                spacing = 2f
                add("text", LinearLayoutWidget().apply {
                    lp {
                        weight(1f)
                        heightMode(SizeMode.MATCH_PARENT)
                    }

                    orientation = Orientation.VERTICAL
                    add("value", dynamicLabel {
                        "%s  %s".format(Locale.ROOT, factorName(factor), formatDecimal(PropsClientState.get(factor)))
                    }.apply {
                        lp {
                            weight(1f)
                            widthMode(SizeMode.MATCH_PARENT)
                            gravity(Gravity.CENTER_LEFT)
                        }

                        scaleX = 0.78f
                        scaleY = 0.78f
                    })

                    add("effect", dynamicLabel { effectText(factor) }.apply {
                        lp {
                            weight(1f)
                            widthMode(SizeMode.MATCH_PARENT)
                            gravity(Gravity.CENTER_LEFT)
                        }

                        scaleX = 0.58f
                        scaleY = 0.58f
                    })
                })

                toggle(!PropsClientState.isLocked(factor), "lock") {
                    lp {
                        size(18f, 10f)
                        gravity(Gravity.CENTER)
                    }

                    onCheckedChange { checked ->
                        val locked = !checked
                        PropsClientState.setLockedLocally(factor, locked)
                        MisakaNetworkClient.send(PropsPackets.SetLockPacket(factor, locked))
                    }
                }
            })
        }

        private fun dynamicLabel(value: () -> String): TextWidget = TextWidget(value()).apply {
            setFrameUpdate {
                val updated = value()
                if (text != updated) text = updated
                true
            }
        }

        private fun effectText(factor: AbilityFactor): String {
            val player = Minecraft.getInstance().player
            val effective = player?.getAttributeValue(attribute(factor)) ?: PropsClientState.get(factor)
            return when (factor) {
                AbilityFactor.MUSCLE_STRENGTH -> tr("app.academy.props.effect.muscle").format(
                    Locale.ROOT,
                    formatDecimal(PropsMath.muscleDamageBonus(effective))
                )

                AbilityFactor.ENDURANCE -> tr("app.academy.props.effect.endurance").format(
                    Locale.ROOT,
                    formatDecimal(PropsMath.enduranceHealthBonus(effective))
                )

                AbilityFactor.DEXTERITY -> tr("app.academy.props.effect.dexterity").format(
                    Locale.ROOT,
                    formatDecimal(PropsMath.dexteritySpeedBonus(effective) * 100.0),
                    formatDecimal(PropsMath.dexterityJumpHeightBonus(effective) * 100.0),
                    formatDecimal(PropsMath.dexterityStepHeightBonus(effective)),
                    formatDecimal(PropsMath.dexteritySafeFallDistanceBonus(effective))
                )

                AbilityFactor.PERCEPTION -> tr("app.academy.props.effect.perception").format(
                    Locale.ROOT,
                    formatDecimal(PropsMath.perceptionEnchantmentBonus(effective))
                )

                AbilityFactor.NEURAL_ACTIVITY -> tr("app.academy.props.effect.neural").format(
                    Locale.ROOT,
                    formatDecimal((PropsMath.neuralIterationMultiplier(effective) - 1.0) * 100.0)
                )
            }
        }

        private fun footerText(): String {
            val total = PropsClientState.total()
            val coefficient = PropsClientState.coefficient() * 100.0
            return if (total >= PropsMath.MAX_TOTAL) {
                tr("app.academy.props.footer.full").format(Locale.ROOT, formatDecimal(total))
            } else {
                tr("app.academy.props.footer").format(Locale.ROOT, formatDecimal(total), formatDecimal(coefficient))
            }
        }

        private fun formatDecimal(value: Double): String = String.format(Locale.ROOT, "%.2f", value)
            .trimEnd('0')
            .trimEnd('.')

        private fun factorName(factor: AbilityFactor): String = when (factor) {
            AbilityFactor.MUSCLE_STRENGTH -> tr("attribute.name.academy.muscle_strength")
            AbilityFactor.ENDURANCE -> tr("attribute.name.academy.endurance")
            AbilityFactor.DEXTERITY -> tr("attribute.name.academy.dexterity")
            AbilityFactor.PERCEPTION -> tr("attribute.name.academy.perception")
            AbilityFactor.NEURAL_ACTIVITY -> tr("attribute.name.academy.neural_activity")
        }

        private fun attribute(factor: AbilityFactor) = when (factor) {
            AbilityFactor.MUSCLE_STRENGTH -> PlayerAttributes.MUSCLE_STRENGTH
            AbilityFactor.ENDURANCE -> PlayerAttributes.ENDURANCE
            AbilityFactor.DEXTERITY -> PlayerAttributes.DEXTERITY
            AbilityFactor.PERCEPTION -> PlayerAttributes.PERCEPTION
            AbilityFactor.NEURAL_ACTIVITY -> PlayerAttributes.NEURAL_ACTIVITY
        }
    }

    private fun tr(key: String): String = L10n[key]
}
