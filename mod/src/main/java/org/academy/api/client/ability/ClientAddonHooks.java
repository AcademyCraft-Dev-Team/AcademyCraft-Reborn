package org.academy.api.client.ability;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Camera;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.storage.loot.parameters.LootContextParam;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.academy.api.client.gui.UiFailures;
import org.academy.api.client.hud.HudLayer;
import org.academy.api.client.hud.HudLayers;
import org.academy.api.client.render.post.DirectionalFieldRenderer;
import org.academy.api.client.render.post.DirectionalFieldStyle;
import org.academy.api.client.render.state.CameraRenderState;
import org.academy.api.common.ability.WingPose;
import org.academy.api.common.util.DirectionalArea;
import org.jspecify.annotations.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.*;

public final class ClientAddonHooks {
    public static final LootContextParam<Boolean> HIDE_FIRST_PERSON_HANDS =
            new LootContextParam<>(ResourceLocation.fromNamespaceAndPath("academy", "hide_first_person_hands"));
    private static final List<Runnable> CLIENT_INITS = new CopyOnWriteArrayList<>();
    private static final List<Runnable> DISCONNECT_CLEANUPS = new CopyOnWriteArrayList<>();
    private static final List<Runnable> FRAME_STARTS = new CopyOnWriteArrayList<>();
    private static final List<Function<LivingEntity, @Nullable Integer>> ENTITY_OUTLINES = new CopyOnWriteArrayList<>();
    private static final List<BooleanSupplier> HAS_OUTLINED_TARGETS = new CopyOnWriteArrayList<>();
    private static final List<Supplier<List<DirectionalFieldRenderer.Field>>> INTERFERENCE_FIELDS =
            new CopyOnWriteArrayList<>();
    private static final List<Supplier<List<DirectionalArea>>> INTERFERENCE_AREAS =
            new CopyOnWriteArrayList<>();
    private static final Map<ResourceLocation, Supplier<String>> CATEGORY_HUD_BADGES = new ConcurrentHashMap<>();
    private static final Map<String, Supplier<List<String>>> COMBAT_STATUS = new ConcurrentHashMap<>();
    private static final List<BiConsumer<Camera, ViewportEvent.RenderFog>> FOG_UPDATES = new CopyOnWriteArrayList<>();
    private static final List<Consumer<CameraRenderState>> CAMERA_CAPTURES = new CopyOnWriteArrayList<>();
    private static final List<Predicate<Boolean>> INTERACTION_BLOCKERS = new CopyOnWriteArrayList<>();
    private static final List<Function<Player, @Nullable WingPose>> WING_FLIGHT_POSE_OVERRIDES =
            new CopyOnWriteArrayList<>();

    private ClientAddonHooks() {
    }

    public static void registerCombatStatus(String region, Supplier<List<String>> provider) {
        COMBAT_STATUS.put(region, provider);
    }

    public static boolean hasCombatStatus(String region) {
        return COMBAT_STATUS.containsKey(region);
    }

    public static List<String> combatStatus(String region) {
        var provider = COMBAT_STATUS.get(region);
        return provider == null ? List.of() : provider.get();
    }

    public static void registerFogUpdate(BiConsumer<Camera, ViewportEvent.RenderFog> update) {
        FOG_UPDATES.add(Objects.requireNonNull(update));
    }

    public static void updateFog(Camera camera, ViewportEvent.RenderFog fog) {
        for (var update : FOG_UPDATES) update.accept(camera, fog);
    }

    public static void registerCameraCapture(Consumer<CameraRenderState> capture) {
        CAMERA_CAPTURES.add(Objects.requireNonNull(capture));
    }

    public static void captureCamera(CameraRenderState state) {
        for (var capture : CAMERA_CAPTURES) capture.accept(state);
    }

    public static void registerClientInit(Runnable init) {
        Objects.requireNonNull(init, "init");
        if (!CLIENT_INITS.contains(init)) CLIENT_INITS.add(init);
    }

    public static void registerDisconnectCleanup(Runnable cleanup) {
        Objects.requireNonNull(cleanup, "cleanup");
        if (!DISCONNECT_CLEANUPS.contains(cleanup)) DISCONNECT_CLEANUPS.add(cleanup);
    }

    public static void registerFrameStart(Runnable hook) {
        Objects.requireNonNull(hook, "hook");
        if (!FRAME_STARTS.contains(hook)) FRAME_STARTS.add(hook);
    }

    public static void registerEntityOutline(Function<LivingEntity, @Nullable Integer> provider) {
        Objects.requireNonNull(provider, "provider");
        if (!ENTITY_OUTLINES.contains(provider)) ENTITY_OUTLINES.add(provider);
    }

    public static void registerHasOutlinedTargets(BooleanSupplier supplier) {
        Objects.requireNonNull(supplier, "supplier");
        if (!HAS_OUTLINED_TARGETS.contains(supplier)) HAS_OUTLINED_TARGETS.add(supplier);
    }

    public static void registerInterferenceFields(Supplier<List<DirectionalFieldRenderer.Field>> provider) {
        Objects.requireNonNull(provider, "provider");
        if (!INTERFERENCE_FIELDS.contains(provider)) INTERFERENCE_FIELDS.add(provider);
    }

    public static void registerInterferenceAreas(Supplier<List<DirectionalArea>> provider) {
        Objects.requireNonNull(provider, "provider");
        if (!INTERFERENCE_AREAS.contains(provider)) INTERFERENCE_AREAS.add(provider);
    }

    public static void registerCategoryHudBadge(ResourceLocation categoryKey, Supplier<String> badgeSupplier) {
        Objects.requireNonNull(categoryKey, "categoryKey");
        Objects.requireNonNull(badgeSupplier, "badgeSupplier");
        CATEGORY_HUD_BADGES.put(categoryKey, badgeSupplier);
    }

    public static void registerHudOverlay(AddonHudOverlay overlay) {
        HudLayers.register(overlay);
    }

    public static void runClientInits() {
        for (var init : CLIENT_INITS) {
            init.run();
        }
    }

    public static void runDisconnectCleanups() {
        var failures = new UiFailures();
        for (var cleanup : DISCONNECT_CLEANUPS) failures.attempt(cleanup);
        failures.throwIfAny();
    }

    public static void runFrameStarts() {
        for (var hook : FRAME_STARTS) {
            hook.run();
        }
    }

    public static @Nullable Integer entityOutlineColor(LivingEntity entity) {
        Objects.requireNonNull(entity, "entity");
        for (var provider : ENTITY_OUTLINES) {
            var color = provider.apply(entity);
            if (color != null) return color;
        }
        return null;
    }

    public static boolean hasOutlinedTargets() {
        for (var supplier : HAS_OUTLINED_TARGETS) {
            if (supplier.getAsBoolean()) return true;
        }
        return false;
    }

    public static List<DirectionalArea> collectInterferenceAreas() {
        return collectInterferenceFields().stream().map(DirectionalFieldRenderer.Field::area).toList();
    }

    public static List<DirectionalFieldRenderer.Field> collectInterferenceFields() {
        if (INTERFERENCE_FIELDS.isEmpty() && INTERFERENCE_AREAS.isEmpty()) return List.of();
        var result = new ArrayList<DirectionalFieldRenderer.Field>();
        for (var provider : INTERFERENCE_FIELDS) result.addAll(provider.get());
        for (var provider : INTERFERENCE_AREAS) {
            for (var area : provider.get()) {
                result.add(new DirectionalFieldRenderer.Field(area, DirectionalFieldStyle.DEFAULT));
            }
        }
        return result;
    }

    public static String categoryHudBadge(@Nullable ResourceLocation categoryKey) {
        if (categoryKey == null) return "";
        var supplier = CATEGORY_HUD_BADGES.get(categoryKey);
        return supplier == null ? "" : supplier.get();
    }

    public static boolean hasCategoryHudBadge(@Nullable ResourceLocation categoryKey) {
        return categoryKey != null && CATEGORY_HUD_BADGES.containsKey(categoryKey);
    }

    public static List<AddonHudOverlay> hudOverlays() {
        return HudLayers.registered().stream()
                .filter(AddonHudOverlay.class::isInstance)
                .map(AddonHudOverlay.class::cast)
                .toList();
    }

    public static void registerWorldInteractionBlocker(Predicate<Boolean> blocker) {
        INTERACTION_BLOCKERS.add(Objects.requireNonNull(blocker));
    }

    public static boolean blocksWorldInteraction(boolean attempted) {
        for (var blocker : INTERACTION_BLOCKERS) if (blocker.test(attempted)) return true;
        return false;
    }

    public static void registerWingFlightPoseOverride(
            Function<Player, @Nullable WingPose> override
    ) {
        WING_FLIGHT_POSE_OVERRIDES.add(Objects.requireNonNull(override));
    }

    public static @Nullable WingPose wingFlightPoseOverride(Player avatar) {
        for (var override : WING_FLIGHT_POSE_OVERRIDES) {
            var pose = override.apply(avatar);
            if (pose != null) return pose;
        }
        return null;
    }

    public interface CameraOverrides {
        void academy$applyAddonView();

        boolean academy$ignoreViewCollision();
    }

    public interface AddonHudOverlay extends HudLayer {
        void perform(double mouseX, double mouseY, float deltaPartialTick);

        void render(RenderTarget target);
    }
}
