package org.academy.api.client.config

import net.minecraft.resources.Identifier
import org.academy.api.common.ability.Skill
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import java.util.function.Function
import java.util.function.IntConsumer
import java.util.function.IntSupplier
import java.util.function.Supplier
import kotlin.math.roundToInt

/**
 * Registers client-side, per-skill settings displayed by the Skill Settings app.
 * Modules keep unrelated skill options isolated and allow new settings to be added
 * without changing the app implementation.
 */
object SkillSettingsRegistry {
    private val modulesBySkill = LinkedHashMap<Identifier, LinkedHashMap<String, Module>>()

    @Synchronized
    fun register(skill: Skill, module: Module) {
        register(skill.key, module)
    }

    @Synchronized
    fun register(skillId: Identifier, module: Module) {
        val modules = modulesBySkill.getOrPut(skillId) { LinkedHashMap() }
        check(modules.putIfAbsent(module.id, module) == null) {
            "Skill settings module '${module.id}' is already registered for $skillId"
        }
    }

    @Synchronized
    fun unregister(skillId: Identifier, moduleId: String) {
        modulesBySkill[skillId]?.let { modules ->
            modules.remove(moduleId)
            if (modules.isEmpty()) modulesBySkill.remove(skillId)
        }
    }

    @Synchronized
    fun getModules(skill: Skill): List<Module> {
        return modulesBySkill[skill.key]?.values?.toList() ?: emptyList()
    }

    data class Module(
        val id: String,
        val titleKey: String,
        val entries: List<Entry>
    ) {
        init {
            require(id.isNotBlank()) { "Skill settings module id cannot be blank" }
            require(entries.map(Entry::id).distinct().size == entries.size) {
                "Skill settings module '$id' contains duplicate entry ids"
            }
        }
    }

    sealed interface Entry {
        val id: String
        val labelKey: String
    }

    /** With [available], the widget mirrors [getter] until its backing service confirms a change. */
    data class Toggle @JvmOverloads constructor(
        override val id: String,
        override val labelKey: String,
        val getter: BooleanSupplier,
        val setter: Consumer<Boolean>,
        val available: BooleanSupplier? = null,
        val status: Supplier<String>? = null
    ) : Entry

    data class IntegerRange(
        override val id: String,
        override val labelKey: String,
        val min: Int,
        val max: Int,
        val step: Int = 1,
        val getter: IntSupplier,
        val setter: IntConsumer
    ) : Entry {
        init {
            require(min <= max) { "Integer setting '$id' has an invalid range" }
            require(step > 0) { "Integer setting '$id' must use a positive step" }
        }
    }

    data class Choice(
        override val id: String,
        override val labelKey: String,
        val optionKeys: List<String>,
        val getter: IntSupplier,
        val setter: IntConsumer,
        val available: BooleanSupplier,
        val unavailableKey: String
    ) : Entry {
        init {
            require(optionKeys.isNotEmpty()) { "Choice setting '$id' must have at least one option" }
            require(optionKeys.none(String::isBlank)) {
                "Choice setting '$id' contains an empty option translation key"
            }
        }

        fun clampIndex(index: Int): Int = index.coerceIn(optionKeys.indices)
    }

    fun interface FloatSupplier {
        fun getAsFloat(): Float
    }

    data class FloatRange @JvmOverloads constructor(
        override val id: String,
        override val labelKey: String,
        val min: Float,
        val max: Float,
        val step: Float = 0.05f,
        val getter: FloatSupplier,
        val setter: Consumer<Float>,
        val commit: Runnable,
        val formatter: Function<Float, String>? = null
    ) : Entry {
        init {
            require(min.isFinite() && max.isFinite() && min <= max) {
                "Float setting '$id' has an invalid range"
            }
            require(step.isFinite() && step > 0f) {
                "Float setting '$id' must use a positive finite step"
            }
        }

        fun formatValue(value: Float): String {
            formatter?.let { return it.apply(value) }
            val range = max - min
            val normalized = if (range > 0f) ((value - min) / range).coerceIn(0f, 1f) else 0f
            return "${(normalized * 100f).roundToInt()}%"
        }

        fun quantize(value: Float): Float {
            if (!value.isFinite()) return min
            val index = ((value - min) / step).roundToInt()
            return (min + index * step).coerceIn(min, max)
        }
    }

    data class Action(
        override val id: String,
        override val labelKey: String,
        val buttonKey: String,
        val action: Runnable
    ) : Entry
}
