package org.academy.api.client.hud.terminal

import com.google.gson.annotations.SerializedName
import org.academy.api.client.config.KeyBindingConfig
import org.academy.api.common.gson.TypeHandler

class TerminalConfig : KeyBindingConfig() {
    var blurRadius: Float = 20f

    @SerializedName("appOpening")
    private var savedOpening: AppOpening? = null

    internal var appOpening: AppOpening
        get() = savedOpening ?: AppOpening.QUICK
        set(value) {
            savedOpening = value
        }

    class Action private constructor() : TypeHandler<TerminalConfig> {
        override fun getDefault(): TerminalConfig {
            return TerminalConfig()
        }

        override fun getTypeClass(): Class<TerminalConfig> {
            return TerminalConfig::class.java
        }

        companion object {
            val INSTANCE: TypeHandler<TerminalConfig> = Action()
        }
    }
}
