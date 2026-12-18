package org.academy;

import org.academy.api.common.structure.StructureServices;
import org.academy.internal.common.ability.accelerator.skills.lv5.CrossingTheAbyss;
import org.academy.internal.common.structure.RuntimeStructureBlocks;
import org.academy.internal.common.structure.RuntimeStructureControls;
import org.academy.internal.common.structure.RuntimeStructureRegions;
import org.academy.internal.common.structure.RuntimeStructureUpgrades;
import org.academy.internal.common.structure.RuntimeStructureWorld;

import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Mod(AcademyCraft.MOD_ID)
public final class AcademyCraft {
    public static final String MOD_ID = "academy";
    public static final String MOD_NAME = "AcademyCraft";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
    public static final StructureServices STRUCTURES = new StructureServices(
            new RuntimeStructureBlocks(), new RuntimeStructureRegions(), new RuntimeStructureWorld(),
            new RuntimeStructureControls(), new RuntimeStructureUpgrades());
    public static final ExecutorService executorService = Executors.newFixedThreadPool(2, runnable -> {
        var thread = new Thread(runnable, "academy-async");
        thread.setDaemon(true);
        return thread;
    });
    private static final StackWalker STACK_WALKER =
            StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    public static boolean DEBUG_UI = false;

    public AcademyCraft(IEventBus modEventBus) {
        org.academy.api.server.entity.EntityDeathService.install(new org.academy.internal.server.entity.EntityDeathServiceBinding());
        org.academy.api.server.entity.EntityExecutionService.install(new org.academy.internal.server.entity.EntityExecutionServiceBinding());
        org.academy.api.server.entity.EntityVitalTransfers.install(new org.academy.internal.server.entity.EntityVitalTransfersBinding());
        org.academy.api.server.entity.ShieldSuppressionService.install(new org.academy.internal.server.entity.ShieldSuppressionServiceBinding());
        org.academy.api.server.entity.VitalSuppressionService.install(new org.academy.internal.server.entity.VitalSuppressionServiceBinding());
        org.academy.api.server.ability.vector.VectorOperationService.install(new org.academy.internal.server.ability.VectorOperationServiceBinding());
        org.academy.api.server.ability.PortableAbilityResources.install(new org.academy.internal.server.ability.PortableAbilityResourcesBinding());
        org.academy.api.server.ability.VectorGuardActions.install(new org.academy.internal.server.ability.VectorGuardActionsBinding());
        org.academy.api.server.ability.VectorWingActions.install(new org.academy.internal.server.ability.VectorWingActionsBinding());
        org.academy.api.server.ability.accelerator.VectorCombatEffects.install(new org.academy.internal.server.ability.VectorCombatEffectsBinding());
        org.academy.api.server.ability.AcceleratorVisualEffects.install(new org.academy.internal.server.ability.AcceleratorVisualEffectsBinding());
        org.academy.api.server.damage.HealthDamageObservations.install(new org.academy.internal.server.damage.DamageObservationBinding());
        CrossingTheAbyss.installProgramPolicy();
        AcademyCraftRegister.register(modEventBus);
    }

    public static Identifier custom(String namespace, String path) {
        return Identifier.fromNamespaceAndPath(namespace, path);
    }

    public static Identifier vanilla(String name) {
        return Identifier.withDefaultNamespace(name);
    }

    public static Identifier academy(String name) {
        return Identifier.fromNamespaceAndPath(MOD_ID, name);
    }

    public static Logger getLogger() {
        return LoggerFactory.getLogger("academy/" + STACK_WALKER.getCallerClass().getSimpleName());
    }
}
