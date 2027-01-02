package org.academy;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import org.academy.api.common.entitycontrol.MentalControlFeedbackApi;
import org.academy.api.common.structure.StructureServices;
import org.academy.api.server.ability.AcceleratorVisualEffects;
import org.academy.api.server.ability.PortableAbilityResources;
import org.academy.api.server.ability.VectorGuardActions;
import org.academy.api.server.ability.VectorWingActions;
import org.academy.api.server.ability.accelerator.VectorCombatEffects;
import org.academy.api.server.ability.vector.VectorOperationService;
import org.academy.api.server.damage.HealthDamageObservations;
import org.academy.api.server.entity.*;
import org.academy.internal.common.structure.*;
import org.academy.internal.server.ability.*;
import org.academy.internal.server.damage.DamageObservationBinding;
import org.academy.internal.server.entity.*;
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
        EntityDeathService.install(new EntityDeathServiceBinding());
        EntityExecutionService.install(new EntityExecutionServiceBinding());
        EntityVitalTransfers.install(new EntityVitalTransfersBinding());
        ShieldSuppressionService.install(new ShieldSuppressionServiceBinding());
        VitalSuppressionService.install(new VitalSuppressionServiceBinding());
        VectorOperationService.install(new VectorOperationServiceBinding());
        PortableAbilityResources.install(new PortableAbilityResourcesBinding());
        VectorGuardActions.install(new VectorGuardActionsBinding());
        VectorWingActions.install(new VectorWingActionsBinding());
        VectorCombatEffects.install(new VectorCombatEffectsBinding());
        AcceleratorVisualEffects.install(new AcceleratorVisualEffectsBinding());
        HealthDamageObservations.install(new DamageObservationBinding());
        AcademyCraftRegister.register(modEventBus);
        MentalControlFeedbackApi.registerImmuneFeedback(academy("misaka_sister"), (controller, subject) ->
                Component.translatable("message.academy.entity_control.protected.electromagnetic_field"));
    }

    public static ResourceLocation custom(String namespace, String path) {
        return ResourceLocation.fromNamespaceAndPath(namespace, path);
    }

    public static ResourceLocation vanilla(String name) {
        return ResourceLocation.withDefaultNamespace(name);
    }

    public static ResourceLocation academy(String name) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, name);
    }

    public static Logger getLogger() {
        return LoggerFactory.getLogger("academy/" + STACK_WALKER.getCallerClass().getSimpleName());
    }
}
