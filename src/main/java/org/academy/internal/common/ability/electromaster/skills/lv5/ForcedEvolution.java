package org.academy.internal.common.ability.electromaster.skills.lv5;

import org.misaka.api.server.network.ServerReceiveContext;
import org.misaka.api.common.network.packet.Serverbound;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.context.ContextKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.AcademyCraftClient;
import org.academy.AcademyCraftConfig;
import org.academy.api.client.ability.AbilitySystemClient;
import org.academy.api.client.config.KeyBindingConfig;
import org.academy.api.client.hud.ability.ToggleStatusHud;
import org.academy.api.client.input.InputSystem;
import org.academy.api.client.render.Render;
import org.academy.api.client.render.vfx.Vfx;
import org.academy.api.client.render.vfx.VfxFrameContext;
import org.academy.api.client.render.vfx.VfxManager;
import org.academy.api.client.render.vfx.VfxSink;
import org.academy.api.client.render.vfxgraph.arc.EffectArcSource;
import org.academy.api.client.render.vfxgraph.runtime.ActiveEffect;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.api.client.render.vfxgraph.shape.HumanoidSurfacePose;
import org.academy.api.common.ability.AbilityLevel;
import org.academy.api.common.ability.DevCondition;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.arc.data.PathData;
import org.academy.api.common.arc.data.PathFrame;
import org.academy.api.common.arc.data.PropertyType;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.common.damage.TrueHealthDamageSource;
import org.academy.api.common.gson.TypeHandler;
import org.academy.api.common.misaka.MisakaComputeAccess;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.ServerContext;
import org.academy.api.server.ability.SkillAvailability;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.academy.internal.client.render.vfx.WingAvatarRegistry;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.SkillNames;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.proficiency.ProficiencySkillSettings;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.world.damagesource.CategoryDamageRuntime;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.server.ability.SkillFlightController;
import org.academy.internal.server.misaka.MisakaActiveNetworkData;
import org.academy.internal.server.misaka.MisakaNetworkCoverage;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.MisakaNetworkServer;
import org.misaka.api.common.network.annotation.SubscribePacket;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Consumer;

public final class ForcedEvolution extends Skill {
    private static final int SASH_TICKS = 90 * 20;
    private static final int WING_TICKS = 60 * 20;
    private static final int ABYSS_TICKS = 30 * 20;
    private static final int RAMP_TICKS = 20;
    public static final int DURATION = SASH_TICKS + WING_TICKS + ABYSS_TICKS;
    private static final int CONFIRM_TICKS = 10;
    public static final int COOLDOWN = 60 * 20;
    private static final int RESERVATION = 100;

    public ForcedEvolution() {
        super(Builder.of(AbilityCategories.ELECTROMASTER.get())
                .level(AbilityLevel.LEVEL5)
                .energyCost(100_000)
                .cpCost(RESERVATION)
                .iterationTicks(20)
                .dependsOn(Skills.RAILGUN, Skills.IRON_SAND_ARSENAL)
                .devCondition(new DevCondition.LevelCondition(AbilityLevel.LEVEL5))
                .devCondition(new DevCondition.DependencyCondition("Railgun", "academy:railgun"))
                .devCondition(new DevCondition.DependencyCondition("Iron Sand Arsenal", "academy:iron_sand_arsenal")));
    }

    public enum Phase {
        OFF(-1, 1, 1, 1, 1),
        SASH(0, 1.20f, 1.10f, 1.25f, 1.50f),
        WING(SASH_TICKS, 1.50f, 1.25f, 1.50f, 2),
        ABYSS(SASH_TICKS + WING_TICKS, 2.00f, 1.50f, 2, 3);

        public final int start;
        public final float damage;
        public final float range;
        private final float capacity;
        private final float recovery;

        Phase(int start, float damage, float range, float capacity, float recovery) {
            this.start = start;
            this.damage = damage;
            this.range = range;
            this.capacity = capacity;
            this.recovery = recovery;
        }

        public static Phase at(int age) {
            if (age < 0 || age >= DURATION) return OFF;
            return age >= ABYSS.start ? ABYSS : age >= WING.start ? WING : SASH;
        }

        public SkillDamageSource source(SkillDamageSource base) {
            if (this == OFF || TrueHealthDamageSource.matches(base) || base.getEntity() == null) return base;
            var type = base.getEntity().level().registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE)
                    .getOrThrow(DamageTypes.ELECTRO_DAMAGE);
            int points = base.electricalChargePoints();
            if (points < 0) points = CategoryDamageRuntime.chargePoints(base.getSkill().getKey().getPath());
            int boosted = (int) Math.min(Integer.MAX_VALUE, 2L * points);
            return TrueHealthDamageSource.of(base.withDamageType(type).withElectricalChargePoints(boosted));
        }

        private Phase previous() {
            return switch (this) {
                case ABYSS -> WING;
                case WING -> SASH;
                default -> OFF;
            };
        }

        public float capacity(int age) {
            return Mth.lerp(Mth.clamp((age - start) / (float) RAMP_TICKS, 0, 1), previous().capacity, capacity);
        }

        public float recovery(int age) {
            return Mth.lerp(Mth.clamp((age - start) / (float) RAMP_TICKS, 0, 1), previous().recovery, recovery);
        }
    }

    public record State(long startedAt, boolean mastered) {
        public static final State OFF = new State(-1, false);
        public static final StreamCodec<ByteBuf, State> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, State::startedAt, ByteBufCodecs.BOOL, State::mastered, State::new);

        public int effectAge(long now) {
            if (startedAt < 0 || now < startedAt) return -1;
            if (mastered) return Phase.ABYSS.start + RAMP_TICKS;
            long elapsed = now - startedAt;
            return elapsed < DURATION ? (int) elapsed : -1;
        }

        public int appearanceAge(long now, boolean keepSash) {
            int age = effectAge(now);
            return age >= 0 && mastered && keepSash ? Phase.SASH.start + RAMP_TICKS : age;
        }
    }

    private static State state(Entity subject) {
        var type = AttachmentTypes.FORCED_EVOLUTION_STATE.get();
        return subject.hasData(type) ? subject.getData(type) : State.OFF;
    }

    public static int age(Entity subject) {
        return state(subject).effectAge(subject.level().getGameTime());
    }

    public static Phase phase(@Nullable Entity subject) {
        return subject instanceof Player ? Phase.at(age(subject)) : Phase.OFF;
    }

    @Override
    public void initServer(MinecraftServerContext context) {
        MisakaNetworkServer.NETWORK_MANAGER.register(Server.class);
    }

    @Override
    public void initClient() {
        Client.init(this);
    }

    public static final class HoldPacket implements Serverbound {
        public static final StreamCodec<ByteBuf, HoldPacket> CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, packet -> packet.pressed, HoldPacket::new);
        private final boolean pressed;

        public HoldPacket(boolean pressed) {
            this.pressed = pressed;
        }
    }

    public static final class Server {
        private static final Map<Player, EvolutionContext> CONTEXTS = createContextMap();

        @SubscribePacket
        public static void handle(HoldPacket packet, ServerReceiveContext received) {
            hold(received.player(), packet.pressed);
        }

        public static void hold(ServerPlayer player, boolean pressed) {
            var context = CONTEXTS.get(player);
            if (context != null) {
                if (!pressed) {
                    context.released = true;
                    if (!context.active) context.unregister();
                } else if (context.released && state(player).mastered()) {
                    context.unregister();
                }
                return;
            }
            var skill = Skills.FORCED_EVOLUTION.get();
            if (!pressed || !SkillAvailability.requestExecution(player, skill, false)) return;
            long remaining = player.getData(AttachmentTypes.FORCED_EVOLUTION_COOLDOWN.get())
                    - player.level().getGameTime();
            if (remaining > 0) {
                player.sendOverlayMessage(Component.translatable("message.academy.evolution_cooldown", (remaining + 19) / 20));
                return;
            }
            var pending = new EvolutionContext(player);
            CONTEXTS.put(player, pending);
            AbilitySystemServer.registerContext(pending);
        }

        private static boolean connected(ServerPlayer player) {
            var network = MisakaActiveNetworkData.get(player.level().getServer()).getActive(player).orElse(null);
            if (network == null || !MisakaNetworkCoverage.canUseMisakaService(player.level(), network, player.blockPosition())) {
                return false;
            }
            var allocation = MisakaComputeAccess.get().snapshot(player, network, Skills.FORCED_EVOLUTION.get().getKey());
            return allocation.access() && network.equals(allocation.budgetNetwork()) && allocation.budget() > 0;
        }
    }

    public static final class EvolutionContext extends ServerContext {
        private final ResourceKey<Level> dimension;
        private final long pressedAt;
        private boolean active;
        private boolean released;
        private boolean ended;

        private EvolutionContext(ServerPlayer player) {
            super(player);
            dimension = level().dimension();
            pressedAt = level().getGameTime();
        }

        @SubscribeEvent
        public void tick(ServerTickEvent.Pre ignored) {
            if (ended) return;
            var skill = Skills.FORCED_EVOLUTION.get();
            var id = player.getUUID();
            if (player.hasDisconnected() || (!dimension.equals(level().dimension()) && !state(player).mastered())
                    || !SkillAvailability.requestExecution(player, skill, true)) {
                unregister();
                return;
            }
            if (active) {
                var current = state(player);
                boolean mastered = skill.hasProficiencyMilestone(player, 3);
                if (current.mastered() != mastered) {
                    applyState(new State(current.startedAt(), mastered));
                }
                if (age(player) < 0 || !AbilitySystemServer.getSystem(player).ensurePermanentOccupation(id, RESERVATION, skill)) {
                    unregister();
                } else {
                    if (player.getAbilities().flying) player.resetFallDistance();
                    skill.reportActivity(player, true);
                }
                return;
            }
            long now = level().getGameTime();
            if (now - pressedAt < CONFIRM_TICKS) return;
            if (!Server.connected(player)) {
                player.sendOverlayMessage(Component.translatable("message.academy.evolution_network"));
                unregister();
                return;
            }
            if (!AbilitySystemServer.getSystem(player).ensurePermanentOccupation(id, RESERVATION, skill)) {
                player.sendOverlayMessage(Component.translatable("message.academy.evolution_cp"));
                unregister();
                return;
            }
            active = true;
            skill.reportTrigger(player);
            applyState(new State(now, skill.hasProficiencyMilestone(player, 3)));
            SkillFlightController.setSource(player, skill.getKey(), true);
            if (!player.onGround() && player.mayFly()) {
                player.getAbilities().flying = true;
                player.resetFallDistance();
                player.onUpdateAbilities();
            }
        }

        private void applyState(State next) {
            player.setData(AttachmentTypes.FORCED_EVOLUTION_STATE.get(), next);
            AbilitySystemServer.getSystem(player).getIronSandResourceService().reconcileCapacity(player);
        }

        @SubscribeEvent
        public void expire(ServerTickEvent.Post ignored) {
            if (active && !ended && age(player) < 0) unregister();
        }

        @Override
        protected void onUnregistered() {
            ended = true;
            Server.CONTEXTS.remove(player, this);
            if (!active) return;
            var skill = Skills.FORCED_EVOLUTION.get();
            applyState(State.OFF);
            player.setData(AttachmentTypes.FORCED_EVOLUTION_COOLDOWN.get(), level().getGameTime() + COOLDOWN);
            AbilitySystemServer.getSystem(player).releaseMaintenanceOccupation(player.getUUID(), skill.getKeyString());
            SkillFlightController.setSource(player, skill.getKey(), false);
            player.resetFallDistance();
        }
    }

    public static final class Client {
        public static final String KEY = SkillNames.FORCED_EVOLUTION + "_hold";
        public static Config CONFIG = new Config();

        private static void init(ForcedEvolution skill) {
            AcademyCraftConfig.registerTypeHandler(skill.getKey(), new Config.Action());
            CONFIG = AcademyCraftClient.Config.INSTANCE.getConfig(skill.getKey());
            InputSystem.addMaintainedKeyBinding(KEY, CONFIG.getKeyBinding(KEY,
                            InputSystem.combo(InputSystem.InputType.KEYBOARD, InputConstants.KEY_V,
                                    InputConstants.PRESS, InputConstants.MOD_ALT)),
                    _ -> {
                        var player = Minecraft.getInstance().player;
                        if (player != null && (state(player).mastered() || AbilitySystemClient.canUseSkill(skill))) {
                            MisakaNetworkClient.send(new HoldPacket(true));
                        }
                    }, _ -> {
                        if (Minecraft.getInstance().player != null) MisakaNetworkClient.send(new HoldPacket(false));
                    }, _ -> {}, () -> Minecraft.getInstance().player != null && Minecraft.getInstance().gui.screen() == null
                            && (state(Minecraft.getInstance().player).mastered() || AbilitySystemClient.canUseSkillSilently(skill)));
            ToggleStatusHud.Companion.registerStateProvider(skill, () -> phase(Minecraft.getInstance().player) != Phase.OFF);
            ToggleStatusHud.Companion.registerDetailProvider(skill, () -> {
                var player = Minecraft.getInstance().player;
                int age = player == null ? -1 : age(player);
                if (age < 0) return "";
                if (state(player).mastered()) return "PHASE 5.3  ∞";
                var phase = Phase.at(age);
                int end = switch (phase) {
                    case SASH -> Phase.WING.start;
                    case WING -> Phase.ABYSS.start;
                    default -> DURATION;
                };
                int seconds = (end - age + 19) / 20;
                return (phase == Phase.ABYSS && seconds <= 3 ? "!  " : "") + "PHASE 5." + phase.ordinal() + "  " + seconds + "s";
            });
            VfxManager.INSTANCE.spawn(new Vfx() {
                @Override
                public void sample(VfxFrameContext frame, VfxSink sink) {
                    Client.sample(frame);
                }

                @Override
                public boolean isAlive() {
                    return true;
                }
            });
            NeoForge.EVENT_BUS.addListener(Client::logout);
        }

        public static final class Config extends KeyBindingConfig {
            public static final class Action implements TypeHandler<Config> {
                @Override
                public Config getDefault() {
                    return new Config();
                }

                @Override
                public Class<Config> getTypeClass() {
                    return Config.class;
                }
            }
        }

        private static final ContextKey<Appearance> APPEARANCE = new ContextKey<>(AcademyCraft.academy("forced_evolution"));
        private static final Map<Integer, Light> LIGHTS = new HashMap<>();
        private static final float PIXEL = 1f / 16;

        public static int appearanceAge(Entity entity) {
            var current = state(entity);
            boolean keepSash = current.mastered() && entity instanceof Player player
                    && ProficiencySkillSettings.isEnabled(player, ProficiencySkillSettings.FORCED_EVOLUTION_KEEP_SASH);
            return current.appearanceAge(entity.level().getGameTime(), keepSash);
        }

        private record Appearance(float age, float time, float clearance, boolean slim) {
            boolean masked() {
                return age >= Phase.ABYSS.start + 4;
            }
        }

        public static void extract(Entity entity, AvatarRenderState state, float partialTick) {
            int age = appearanceAge(entity);
            if (age < Phase.WING.start || state.isInvisible || state.isSpectator) {
                state.setRenderData(APPEARANCE, null);
                return;
            }
            float clearance = 1;
            if (age >= Phase.ABYSS.start) {
                var box = entity.getBoundingBox();
                for (var shape : entity.level().getBlockCollisions(entity, box.expandTowards(0, -1, 0))) {
                    clearance = Math.min(clearance, (float) Math.max(0, box.minY - shape.bounds().maxY));
                }
            }
            boolean slim = entity instanceof AbstractClientPlayer player
                    && player.getSkin().model() == PlayerModelType.SLIM;
            state.setRenderData(APPEARANCE, new Appearance(age + partialTick, entity.tickCount + partialTick, clearance, slim));
        }

        public static boolean masked(LivingEntityRenderState state) {
            if (!(state instanceof AvatarRenderState)) return false;
            var appearance = state.getRenderData(APPEARANCE);
            return appearance != null && appearance.masked();
        }

        public static void pose(HumanoidModel<?> model, AvatarRenderState state) {
            var appearance = state.getRenderData(APPEARANCE);
            if (appearance == null || appearance.age < Phase.WING.start || appearance.masked()
                    || state.isUsingItem || state.attackTime > 0 || !state.rightHandItemStack.isEmpty()
                    || state.isFallFlying || state.swimAmount > 0) return;
            float deploy = unit((appearance.age - Phase.WING.start) / 8)
                    * unit((Phase.ABYSS.start + 4 - appearance.age) / 4);
            var arm = model.rightArm;
            arm.zRot = Mth.lerp(deploy, arm.zRot, Mth.HALF_PI);
            arm.yRot *= 1 - deploy;
            arm.xRot *= 1 - deploy;
            HumanoidSurfacePose.capture(state.id, model);
        }

        private static float unit(float value) {
            return Mth.clamp(value, 0, 1);
        }

        private static void logout(ClientPlayerNetworkEvent.LoggingOut ignored) {
            LIGHTS.values().forEach(Light::stop);
            LIGHTS.clear();
        }

        private static void sample(VfxFrameContext ctx) {
            var mc = Minecraft.getInstance();
            var level = mc.level;
            if (level == null || !VfxGraphManager.INSTANCE.isInitialized()) return;
            LIGHTS.values().removeIf(light -> {
                if (light.actor.level() == level && !light.actor.isRemoved() && light.visible()) return false;
                light.stop();
                return true;
            });
            for (var player : level.players()) {
                int age = appearanceAge(player);
                if (age < 0 || age >= Phase.ABYSS.start + 10 || player.isInvisible() || player.isSpectator()
                        || !player.isAlive() || player == mc.player && mc.options.getCameraType().isFirstPerson()) continue;
                var root = WingAvatarRegistry.entries().get(player.getId());
                var parts = HumanoidSurfacePose.get(player.getId());
                if (root == null || parts == null) continue;
                var light = LIGHTS.computeIfAbsent(player.getId(), _ -> new Light(player));
                light.update(ctx, root, parts, age + ctx.partialTick());
            }
        }

        private static final class CurveEmission implements EffectArcSource.Strips {
            private final Consumer<CurveEmission> emit;
            private final List<Stroke> strokes = new ArrayList<>();
            private final List<PathData> paths = new ArrayList<>();

            CurveEmission(Consumer<CurveEmission> emit) {
                this.emit = emit;
            }

            Stroke add() {
                int index = paths.size();
                if (index == strokes.size()) strokes.add(new Stroke());
                var stroke = strokes.get(index);
                stroke.reset();
                paths.add(stroke.data);
                return stroke;
            }

            @Override
            public List<PathData> sampleStrips(float timeSeconds) {
                paths.clear();
                emit.accept(this);
                for (int i = 0; i < paths.size(); i++) strokes.get(i).finish();
                return paths;
            }
        }

        private static final class Stroke {
            private final List<PathFrame> frames = new ArrayList<>();
            private final List<Float> widths = new ArrayList<>();
            private final PathData data = new PathData(frames);
            private int count;

            void reset() {
                count = 0;
            }

            void addPoint(float x, float y, float z, float width, float nx, float ny, float nz) {
                if (count == frames.size()) {
                    frames.add(new PathFrame(new Vector3f(), new Vector3f(), new Vector3f()));
                    widths.add(width);
                }
                var frame = frames.get(count);
                ((Vector3f) frame.position()).set(x, y, z);
                frame.normal().set(nx, ny, nz);
                widths.set(count++, width);
            }

            void finish() {
                frames.subList(count, frames.size()).clear();
                widths.subList(count, widths.size()).clear();
                for (int i = 0; i < count; i++) {
                    var before = frames.get(Math.max(0, i - 1)).position();
                    var after = frames.get(Math.min(count - 1, i + 1)).position();
                    var tangent = frames.get(i).tangent().set(after).sub(before);
                    if (tangent.lengthSquared() < 1e-6f) tangent.set(0, 0, 1);
                    else tangent.normalize();
                }
                data.setProperty(PropertyType.THICKNESS, widths);
            }
        }

        private static final class Light {
            private final Player actor;
            private final Matrix4f world = new Matrix4f();
            private final Matrix4f head = new Matrix4f();
            private final Vector3f hand = new Vector3f();
            private final Vector3f scratch = new Vector3f();
            private final Map<String, ActiveEffect> effects = new HashMap<>();
            private float age;
            private float time;
            private float lag;
            private int lod;

            Light(Player actor) {
                this.actor = actor;
            }

            boolean visible() {
                int age = appearanceAge(actor);
                return age >= 0 && age < Phase.ABYSS.start + 10 && actor.isAlive() && !actor.isSpectator()
                        && !actor.isInvisible() && WingAvatarRegistry.entries().get(actor.getId()) != null
                        && (actor != Minecraft.getInstance().player || !Minecraft.getInstance().options.getCameraType().isFirstPerson());
            }

            void stop() {
                effects.values().forEach(ActiveEffect::stop);
                effects.clear();
            }

            void update(VfxFrameContext ctx, Matrix4f root, Matrix4f[] parts, float age) {
                this.age = age;
                time = actor.tickCount + ctx.partialTick();
                var camera = ctx.camera().pos();
                world.translation(camera).mul(root).scale(PIXEL);
                head.scaling(16).mul(parts[HumanoidSurfacePose.HEAD]).scale(PIXEL);
                parts[HumanoidSurfacePose.RIGHT_ARM].transformPosition(hand.set(-.7f * PIXEL, 10 * PIXEL, 0)).mul(16);
                lag = Math.min(6, (float) actor.getDeltaMovement().horizontalDistance() * 9);
                double distance = actor.distanceToSqr(camera.x, camera.y, camera.z);
                lod = distance > 48 * 48 ? 4 : distance > 24 * 24 ? 2 : 1;
                graph("ribbons", age < Phase.WING.start + 5, this::ribbons);
                graph("wing", age >= Phase.WING.start + 4 && age < Phase.ABYSS.start + 4, this::wing);
                graph("crown", age >= Phase.WING.start, this::crown);
            }

            private void graph(String name, boolean visible, Consumer<CurveEmission> emit) {
                var effect = effects.get(name);
                if (!visible) {
                    if (effect != null) {
                        effect.stop();
                        effects.remove(name);
                    }
                    return;
                }
                if (effect == null || effect.isStopped()) {
                    effect = VfxGraphManager.INSTANCE.spawn(AcademyCraft.academy("vfxgraph/phase_next_" + name), new Vector3f());
                    effect.bindArcs("paths", new CurveEmission(emit));
                    effect.setRenderDistance(128);
                    effect.bindReplaySubject(actor);
                    effects.put(name, effect);
                }
                effect.setTransform(world);
                effect.setCullingSphere(actor.position().add(0, 1, 0).toVector3f(), 7);
            }

            private void path(CurveEmission out, float scale, float... xyzw) {
                if (scale <= 0) return;
                var arc = out.add();
                for (int i = 0; i < xyzw.length; i += 4) {
                    arc.addPoint(xyzw[i], xyzw[i + 1], xyzw[i + 2], xyzw[i + 3] * scale, 0, 0, 1);
                }
            }

            private void diamond(CurveEmission out, float width, float x, float y, float z, float dx, float dy, float half) {
                float k = half / (float) Math.hypot(dx, dy);
                for (int s = -1; s <= 1; s += 2) {
                    path(out, width, x, y, z, .12f, x + dx * .48f - s * dy * k, y + dy * .48f + s * dx * k, z,
                            .46f, x + dx, y + dy, z, .08f);
                }
            }

            private void ribbons(CurveEmission out) {
                float fade = unit((Phase.WING.start + 5 - age) / 5);
                float main = unit((age - 3) / 5) * fade;
                float tail = unit((age - 8) / 4) * fade;
                for (int s = -1; s <= 1; s += 2) {
                    float t = time + s * 6;
                    float pulse = .17f * Mth.sin(t * 1.6f);
                    float drift = .65f * Mth.sin(t * .105f);
                    var horn = out.add();
                    if (horn != null) {
                        for (int i = 0; i <= 16; i++) {
                            float f = i / 16f;
                            head.transformPosition(scratch.set(s * (2.65f + f * 7.3f), -6.6f - 5.6f * f
                                    + Mth.sin(f * 15 + t * .35f) * (.63f + pulse) * Mth.sin(f * Mth.PI), -4.18f + 4 * f * f));
                            horn.addPoint(scratch.x, scratch.y, scratch.z, unit(age / 3) * fade * (.52f - .5f * f), 0, 0, 1);
                        }
                    }
                    diamond(out, tail * 1.45f, 12.3f * s, -7, 2, 6 * s, -5.8f, 1.36f);
                    path(out, main, 12.3f * s, -7, 2, .48f, 11.15f * s, -3.8f, 3, .65f,
                            (8.35f + pulse) * s, -.6f, 4, .52f, 5.4f * s, 2, 4.8f, .39f,
                            (6.65f - pulse) * s, 5, 4.4f, .4f, 10.3f * s, 7.9f, 1.5f, .52f,
                            13.1f * s, 8.65f, -1.8f, .49f);
                    diamond(out, main * 1.13f, 13.1f * s, 8.65f, -1.8f, 5.1f * s, 2.1f + drift, .94f);
                    path(out, main, 13.1f * s, 8.65f, -1.8f, .48f, 9.35f * s, 9.45f, -3.7f, .56f,
                            5.3f * s, 10.45f + drift * .4f, -4.5f, .74f, 7.35f * s, 12.6f, -4, .43f,
                            10.6f * s, 15.35f + pulse, -3, .51f, 14.15f * s, 18.6f, -2, .41f);
                    path(out, tail, 14.15f * s, 18.6f, -2, .41f, (15.4f + drift) * s, 20.7f, .1f, .49f,
                            (15.6f + drift) * s, 22.4f, 1 + lag * .35f, .58f, 14.85f * s, 23.7f, 2 + lag * .5f, .69f,
                            12 * s, 25.5f + drift, 3 + lag, .46f, 10.2f * s, 25.9f + drift, 3.4f + lag, .41f,
                            8.75f * s, 25.6f + drift, 3.5f + lag, .48f, 7.1f * s, 24 + drift, 4 + lag, .41f,
                            5.3f * s, 21.2f, 4 + lag, .28f, 1.7f * s, 19.9f, 4.3f + lag, .03f);
                    path(out, tail, (15.4f + drift) * s, 20.7f, .1f, .21f, (13.4f + drift) * s, 22.8f,
                            1.8f + lag * .45f, .44f, 12.5f * s, 25.25f + drift, 3 + lag, .11f);
                }
            }

            private void fan(CurveEmission out, float deploy, float... points) {
                if (deploy <= 0) return;
                var arc = out.add();
                for (int i = 0; i < points.length; i += 3) {
                    float u = -points[i] / 724;
                    arc.addPoint(hand.x + points[i] * deploy * .075f,
                            hand.y + points[i + 1] * deploy * .075f + u * Mth.sin(age * .12f) * .75f,
                            hand.z + u * (lag + 3.5f), points[i + 2] * deploy * .075f, 0, 0, 1);
                }
            }

            private void vane(CurveEmission out, float deploy, float x, float y, float bend, float tx, float ty) {
                var arc = out.add();
                int steps = 24 / lod;
                for (int i = 0; i <= steps; i++) {
                    float f = i / (float) steps;
                    float g = 1 - f;
                    float a = x * g * g * g + 3 * (x - bend) * g * g * f + 3 * (tx - 42) * g * f * f + tx * f * f * f;
                    float b = y * g * g * g + 3 * (y - 110) * g * g * f + 3 * (ty + 71) * g * f * f + ty * f * f * f;
                    arc.addPoint(hand.x + a * deploy * .075f, hand.y + b * deploy * .075f + f * Mth.sin(age * .17f + x),
                            hand.z - a * .004f + f * lag, deploy * (.03f + 2.5f * g * g * Mth.sin(f * Mth.PI)), 0, 0, 1);
                }
            }

            private void blade(CurveEmission out, float deploy, float x, float y, float w, float h, boolean hollow) {
                if (hollow) {
                    fan(out, deploy, x, y, 1, x - w * .37f, y + h * .59f, 7, x - w, y + h, 1);
                    fan(out, deploy, x, y, 1, x - w * .6f, y + h * .42f, 7, x - w, y + h, 1);
                } else {
                    fan(out, deploy, x, y, 1, x - w * .48f, y + h * .5f, (w + h) * .18f, x - w, y + h, .5f);
                }
            }

            private void wing(CurveEmission out) {
                float t = age - Phase.WING.start;
                float fade = unit((Phase.ABYSS.start + 4 - age) / 4);
                float deploy = unit((t - 4) / 4) * fade;
                fan(out, deploy, 0, 0, 17, -86, -11, 25, -160, -29, 14, -264, -53, 24,
                        -343, -67, 16, -428, -92, 23, -568, -102, 32, -696, -114, 0);
                fan(out, deploy, 0, 0, 18, -115, -5, 13, -176, -14, 8, -283, -20, 12,
                        -370, -31, 6, -473, -37, 12, -568, -51, 7, -719, -73, 0);
                fan(out, deploy, -10, -2, 2, -73, -33, 13, -104, -41, 7, -163, -83, 20, -208, -106, 0);
                fan(out, deploy, -142, -24, 0, -218, -56, 16, -264, -71, 9, -293, -106, 0);
                fan(out, deploy, -310, -61, 0, -400, -85, 15, -476, -129, 0);
                fan(out, deploy, -470, -92, 0, -566, -115, 12, -468, -136, 0);
                fan(out, deploy, 0, -2, 1, -29, -32, 8, -52, -67, 0);
                vane(out, deploy, -586, -106, 91, -290, -318);
                vane(out, deploy, -354, -80, 122, -228, -308);
                vane(out, deploy, -163, -54, 185, 49, -234);
                for (int i = 0; i < 8; i += lod) {
                    float growth = unit((t - 8 - i * .55f) / 2) * unit((Phase.ABYSS.start + 4 - age - i * .4f) / 1.2f);
                    float x = -16 - 44 * i - i * i * 1.3f;
                    float y = 17 + 1.3f * i + .34f * i * i + Mth.sin(age * .16f - i) * 2.4f;
                    float w = 19 + i * 8.2f + i * i * 1.2f;
                    float h = 42 + 9 * i + i * i * .52f;
                    blade(out, growth, x, y, w, h, i == 5 || i == 7);
                    blade(out, growth, x - 8 - w * .75f, y + h + 10, 15 + i * 9 + i * i * 1.30f,
                            30 + i * 8 + i * i * .72f, i == 3 || i == 7);
                }
                fan(out, deploy * unit((t - 11) / 3), -454, 62, 0, -550, 160, 24, -620, 235, 16, -724, 366, 0);
            }

            private void crown(CurveEmission out) {
                float scale = unit((age - Phase.WING.start) / 4) * unit((Phase.ABYSS.start + 10 - age) / 6);
                head.transformPosition(scratch.set(0, -3.8f, -4.35f));
                var x = scratch.x;
                var y = scratch.y;
                var z = scratch.z;
                for (int s = -1; s <= 1; s += 2) {
                    path(out, scale, x, y, z, .1f, x + s * 2.36f, y - 5.5f, z, .88f, 0, -15, 0, .16f);
                }
                path(out, scale, 0, -14.6f, 0, .45f, 0, -20, 0, .18f, 0, -24.45f, 0, .05f);
                var orb = out.add();
                if (orb != null) {
                    for (int i = 0; i <= 12; i++) {
                        float a = i * Mth.PI / 12;
                        orb.addPoint(0, -24.45f + Mth.cos(a), 0, scale * 2 * Mth.sin(a), 0, 0, 1);
                    }
                }
                for (int ring = 0; ring < 2; ring++) {
                    var arc = out.add();
                    int steps = 40 / lod;
                    for (int i = 0; i <= steps; i++) {
                        float angle = i * Mth.TWO_PI / steps;
                        float r = (ring == 0 ? 4.1f : 5.3f) * (1 + .15f * Mth.cos(2 * angle));
                        arc.addPoint(Mth.cos(angle) * r, -19 - 4 * ring + Mth.sin(angle) * .33f,
                                Mth.sin(angle) * r * .69f, .28f * scale, Mth.cos(angle), 0, Mth.sin(angle));
                    }
                }
                path(out, scale, 4, 1, 3, .1f, 8, 6, 1, .48f, 10.8f, 10, -1, .38f, 13, 13, -1, .35f);
                diamond(out, scale, 13, 13, -1, 2, 5.4f, 1.04f);
                for (int i = 0; i < 4; i++) {
                    diamond(out, scale, -4.7f + i * 2.7f, 23 + 2.6f * (i % 3), 1.7f, -.95f + i * .46f,
                            4.5f + i * .45f, .63f);
                }
            }
        }

        public static void submitMask(AvatarRenderState state, PoseStack stack, SubmitNodeCollector collector) {
            var appearance = state.getRenderData(APPEARANCE);
            var parts = HumanoidSurfacePose.get(state.id);
            if (appearance == null || !appearance.masked() || parts == null) return;
            collector.submitCustomGeometry(stack, Render.RenderTypes.POS_COLOR_QUADS,
                    (pose, buffer) -> new Mask(pose.pose(), buffer).draw(appearance, parts));
        }

        public static boolean hand(PoseStack stack, SubmitNodeCollector collector, ModelPart arm, boolean right) {
            var player = Minecraft.getInstance().player;
            if (player == null || appearanceAge(player) < Phase.ABYSS.start + 4 || player.isInvisible()) return false;
            boolean slim = player.getSkin().model() == PlayerModelType.SLIM;
            stack.pushPose();
            arm.translateAndRotate(stack);
            stack.scale(PIXEL, PIXEL, PIXEL);
            collector.submitCustomGeometry(stack, Render.RenderTypes.POS_COLOR_QUADS, (pose, buffer) -> {
                var mask = new Mask(pose.pose(), buffer);
                float width = slim ? 2 : 3;
                mask.box(right ? -width : -1, slim ? -2.5f : -2, -2, right ? 1 : width,
                        slim ? 9.5f : 10, 2, Mask.WHITE, Mask.RIM);
                float x = right ? -width : width;
                float dx = right ? -1 : 1;
                mask.plane(x, 3, x + dx * .8f, 6, x + dx * .4f, 9, x, 7, -1.95f, Mask.WHITE);
            });
            stack.popPose();
            return true;
        }

        private record Edge(int x, int y, int endX, int endY) {
            float at(float height) {
                return x + (height - y) * (endX - x) / (endY - y);
            }
        }

        private record Band(float x1, float x2, float top, float x3, float x4, float bottom) {
        }

        private record Silhouette(List<Edge> rim, List<Band> bands) {
            private static Silhouette cut(int[]... contours) {
                var edges = new ArrayList<Edge>();
                var levels = new TreeSet<Integer>();
                for (var outline : contours) {
                    for (int i = 0; i < outline.length; i += 2) {
                        int next = (i + 2) % outline.length;
                        edges.add(new Edge(outline[i], outline[i + 1], outline[next], outline[next + 1]));
                        levels.add(outline[i + 1]);
                    }
                }
                var bands = new ArrayList<Band>();
                int y = levels.removeFirst();
                for (int bottom : levels) {
                    float mid = (y + bottom) * .5f;
                    var crossing = edges.stream().filter(edge -> (edge.y < mid) != (edge.endY < mid))
                            .sorted(Comparator.comparingDouble(edge -> edge.at(mid))).toList();
                    for (int i = 0; i < crossing.size(); i += 2) {
                        var left = crossing.get(i);
                        var right = crossing.get(i + 1);
                        bands.add(new Band(left.at(y), right.at(y), y, right.at(bottom), left.at(bottom), bottom));
                    }
                    y = bottom;
                }
                return new Silhouette(edges, bands);
            }
        }

        private static final class Mask {
            private static final int INK = 0xff040512;
            private static final int BLACK = 0xff02030b;
            private static final int WHITE = 0xfffffeff;
            private static final int RIM = 0xffdbe8ff;
            private static final Silhouette FORK = Silhouette.cut(
                    new int[]{224, 325, 263, 319, 263, 366, 247, 414, 218, 441, 201, 486, 204, 529, 171, 569,
                            127, 705, 134, 555, 121, 506, 156, 465, 158, 443, 144, 382, 166, 319, 159, 369,
                            170, 406, 171, 366, 193, 290, 191, 346, 202, 381},
                    new int[]{187, 410, 211, 387, 212, 415, 182, 449},
                    new int[]{149, 517, 175, 487, 181, 525, 149, 581, 151, 552});
            private static final Silhouette SPIKE = Silhouette.cut(
                    new int[]{385, 327, 419, 314, 449, 403, 476, 425, 490, 454, 531, 500, 617, 614, 477, 468,
                            456, 439, 405, 407, 390, 367});
            private static final Silhouette RIGHT_SHIN = Silhouette.cut(
                    new int[]{276, 625, 313, 625, 310, 693, 298, 725, 297, 743, 303, 772, 285, 833, 278, 965,
                            268, 822, 257, 777, 243, 695, 273, 654},
                    new int[]{267, 697, 285, 664, 288, 696, 270, 732},
                    new int[]{270, 777, 285, 732, 284, 760, 290, 775, 279, 847});
            private static final Silhouette LEFT_SHIN = Silhouette.cut(
                    new int[]{341, 627, 376, 627, 379, 646, 399, 688, 395, 710, 413, 728, 389, 823, 374, 962,
                            363, 854, 343, 810, 362, 753, 359, 722, 344, 693},
                    new int[]{365, 630, 387, 682, 389, 700, 368, 677},
                    new int[]{364, 694, 394, 739, 386, 790, 374, 775, 378, 743},
                    new int[]{370, 786, 380, 812, 370, 855, 360, 810});
            private final Matrix4f root;
            private final Matrix4f matrix = new Matrix4f();
            private final VertexConsumer vertices;

            Mask(Matrix4f root, VertexConsumer vertices) {
                this.root = root;
                this.vertices = vertices;
                this.matrix.set(root);
            }

            private void point(float x, float y, float z, int color) {
                vertices.addVertex(matrix, x, y, z).setColor(color);
            }

            private void plane(float x1, float y1, float x2, float y2, float x3, float y3, float x4, float y4,
                               float z, int color) {
                point(x1, y1, z, color);
                point(x2, y2, z, color);
                point(x3, y3, z, color);
                point(x4, y4, z, color);
            }

            private void wall(float x1, float y1, float x2, float y2, float near, float far, int color) {
                point(x1, y1, near, color);
                point(x2, y2, near, color);
                point(x2, y2, far, color);
                point(x1, y1, far, color);
            }

            private void box(float x, float y, float z, float x2, float y2, float z2, int front, int side) {
                plane(x, y, x2, y, x2, y2, x, y2, z, front);
                plane(x, y, x2, y, x2, y2, x, y2, z2, front);
                wall(x, y, x, y2, z, z2, side);
                wall(x2, y, x2, y2, z, z2, side);
                wall(x, y, x2, y, z, z2, front);
                wall(x, y2, x2, y2, z, z2, side);
            }

            private void limb(Silhouette shape, float originX, float originY, float depth, float length) {
                matrix.scale(1f / 19, length / 19, 1).translate(-originX, -originY, 0);
                float tip = shape == FORK ? 705 : shape == SPIKE ? 614 : shape == RIGHT_SHIN ? 965 : 962;
                float slope = depth / (tip - originY);
                for (var b : shape.bands) {
                    float top = slope * (tip - b.top);
                    float bottom = slope * (tip - b.bottom);
                    for (int side = -1; side <= 1; side += 2) {
                        point(b.x1, b.top, side * top, WHITE);
                        point(b.x2, b.top, side * top, WHITE);
                        point(b.x3, b.bottom, side * bottom, WHITE);
                        point(b.x4, b.bottom, side * bottom, WHITE);
                    }
                }
                for (var e : shape.rim) {
                    float near = slope * (tip - e.y);
                    float far = slope * (tip - e.endY);
                    point(e.x, e.y, -near, RIM);
                    point(e.endX, e.endY, -far, RIM);
                    point(e.endX, e.endY, far, RIM);
                    point(e.x, e.y, near, RIM);
                }
            }

            private void bone(Matrix4f[] parts, int part) {
                matrix.set(root).mul(parts[part]).scale(PIXEL);
            }

            private void draw(Appearance appearance, Matrix4f[] parts) {
                float time = appearance.time;
                float grow = unit((appearance.age - Phase.ABYSS.start - 4) / 10);
                float fade = unit((DURATION - appearance.age) / 8);
                bone(parts, HumanoidSurfacePose.BODY);
                box(-3.65f, 0, -2, 3.65f, 12, 2, WHITE, RIM);
                box(-3.71f, -.28f, -2.04f, 3.71f, 2.18f, 2.04f, INK, BLACK);
                box(-2.65f, -2, -1.95f, 2.65f, .5f, 1.95f, BLACK, INK);
                for (int side = 0; side < 4; side++) {
                    float half = side % 2 == 0 ? 3.72f : 2.04f;
                    float z = side % 2 == 0 ? -2.06f : -3.73f;
                    for (int i = 0; i < 45; i++) {
                        float sx = Mth.sin(i * 11.17f + side) * half * .95f;
                        float sy = .9f + Mth.sin(i * 4.37f + side) * 1.09f;
                        float r = .024f + .015f * Mth.cos(i * 2.43f);
                        plane(sx, sy - r, sx + r, sy, sx, sy + r, sx - r, sy, z, i % 9 == 0 ? 0xff8988c4 : 0xff38457c);
                    }
                    for (int i = 0; i < 7; i++) {
                        float x = (i - 3) * half / 3.5f;
                        float end = i == 3 ? 5.8f : 1.1f + 2.8f * Math.abs(Mth.cos(i * 7.77f + side));
                        tendril(x, 1.6f, z, half * .39f, .37f * Mth.sin(i), end * (.42f + .58f * grow), .24f,
                                time * .11f + 1.7f * i, INK);
                    }
                    matrix.rotateY(Mth.HALF_PI);
                }
                for (int s = -1; s <= 1; s += 2) {
                    bone(parts, s < 0 ? HumanoidSurfacePose.RIGHT_LEG : HumanoidSurfacePose.LEFT_LEG);
                    box(-1.55f, -.25f, -1.88f, 1.55f, 5.48f, 1.88f, WHITE, RIM);
                    matrix.translate(0, 5.2f, 0);
                    float extent = .37f + .63f * appearance.clearance * grow * fade;
                    limb(s < 0 ? RIGHT_SHIN : LEFT_SHIN, s < 0 ? 291 : 360, 625, .62f, extent);
                    bone(parts, s < 0 ? HumanoidSurfacePose.RIGHT_ARM : HumanoidSurfacePose.LEFT_ARM);
                    if (appearance.slim) matrix.translate(0, -.5f, 0);
                    float armWidth = appearance.slim ? 1.37f : 1.55f;
                    matrix.translate(s * .05f, 0, 0);
                    box(-armWidth, -1.93f, -1.87f, armWidth, .85f, 1.87f, INK, BLACK);
                    for (int i = 0; i < 3; i++) {
                        float x = (i - 1) * .94f;
                        for (int face = -1; face <= 1; face += 2) {
                            tendril(x, .15f, face * 1.89f, 1.26f, s * .63f, 1.4f + i * .37f,
                                    .12f, time * .1f + i, INK);
                        }
                    }
                    limb(s < 0 ? FORK : SPIKE, s < 0 ? 232 : 422, 345, .78f, .58f + .42f * grow * fade);
                }
                bone(parts, HumanoidSurfacePose.HEAD);
                box(-4.03f, -8.03f, -4.03f, 4.03f, .06f, 4.03f, BLACK, INK);
                for (int side = 0; side < 4; side++) {
                    stars(side, time);
                    matrix.rotateY(Mth.HALF_PI);
                }
                for (int i = 0; i < 23; i++) {
                    float y = -8 + (i % 12) * .68f;
                    float phase = time * .089f + i * 2.51f;
                    float length = (3.25f + 4.75f * Math.abs(Mth.cos(i * 3.89f))) * (.52f + .48f * grow) * fade;
                    if (i == 5 || i == 17) length *= 1.38f;
                    float z = -3.7f + i * 7.4f / 22;
                    matrix.translate(3, y, z).rotateZ(-Mth.HALF_PI);
                    tendril(0, 0, 0, i % 3 == 0 ? 1.82f : 1.12f, .98f * Mth.cos(i * 4.6f), length,
                            .45f + .26f * Mth.sin(i), phase, i % 4 == 0 ? INK : BLACK);
                    bone(parts, HumanoidSurfacePose.HEAD);
                }
                matrix.translate(0, -7.7f, -.56f).rotateX(.105f).scale(fade);
                needle(time);
            }

            private void tendril(float x, float y, float z, float width, float dx, float dy, float wave, float phase, int tint) {
                float px = x, py = y, half = width * .5f;
                for (int i = 1; i <= 16; i++) {
                    float f = i / 16f;
                    float nx = x + f * dx + wave * Mth.sin(f * 8.2f - phase) * Mth.sin(f * 2.67f);
                    float ny = y + f * dy;
                    float next = width * .5f * (1 - f) * (1 - .55f * f + .18f * Mth.sin(f * 12 + phase));
                    plane(px - half, py, px + half, py, nx + next, ny, nx - next, ny, z, tint);
                    px = nx;
                    py = ny;
                    half = next;
                }
            }

            private void stars(int face, float time) {
                for (int i = 0; i < 42; i++) {
                    float x0 = i * .19f - 3.99f;
                    float x1 = x0 + .19f;
                    float y0 = -4.3f - .52f * x0 + .12f * Mth.sin(4 * x0);
                    float y1 = -4.3f - .52f * x1 + .12f * Mth.sin(4 * x1);
                    for (int side = -1; side <= 1; side += 2) {
                        int mid = 0xff161839 + Math.round(10 * Mth.sin(x0 * 3 + face)) * 0x010102;
                        point(x0, y0, -4.034f, mid);
                        point(x1, y1, -4.034f, mid);
                        point(x1, y1 + side * (.91f + .17f * Mth.sin(x1 * 6)), -4.034f, BLACK);
                        point(x0, y0 + side * (.91f + .17f * Mth.sin(x0 * 6)), -4.034f, BLACK);
                    }
                }
                int seed = 1147 + face * 177;
                for (int i = 0; i < 275; i++) {
                    seed = seed * 1664525 + 1013904223;
                    float x = ((seed >>> 8) & 65535) * .000121f - 3.96f;
                    seed = seed * 1664525 + 1013904223;
                    float f = ((seed >>> 8) & 65535) / 65535f;
                    float y = i < 165 ? f * 7.9f - 7.95f : -4.3f - .52f * x + (f - .5f) * (i < 230 ? .85f : 2.2f);
                    float size = .018f + .041f * f * f;
                    if (i % 21 == 0) size *= 1.66f + .24f * Mth.sin(time * .18f + i);
                    float z = i < 165 ? -4.05f : -4.04f;
                    int color = i % 29 == 0 ? 0xffd8deff : i % 9 == 0 ? 0xff848cda : i < 165 ? 0xff495586 : 0xff373577;
                    plane(x, y - size, x + size, y, x, y + size, x - size, y, z, color);
                }
            }

            private void needle(float time) {
                for (int i = 0; i < 4; i++) {
                    plane(-.59f, .3f, .59f, .3f, 0, -7.7f, 0, -7.7f, 0, BLACK);
                    matrix.rotateY(Mth.HALF_PI);
                }
                matrix.translate(0, -2.76f, 0).rotateZ(-.108f).rotateY(time * Mth.TWO_PI / 200);
                for (int i = 0; i < 96; i++) {
                    float a = i * Mth.TWO_PI / 96;
                    float b = (i + 1) * Mth.TWO_PI / 96;
                    ring(a, false);
                    ring(a, true);
                    ring(b, true);
                    ring(b, false);
                    ring(a, true);
                    ring(b, true);
                    matrix.translate(0, .13f, 0);
                    ring(b, true);
                    ring(a, true);
                    matrix.translate(0, -.13f, 0);
                }
            }

            private void ring(float angle, boolean outer) {
                float edge = Math.max(0, 1 - Math.abs(Mth.sin(angle * 2)) * 4.6f);
                float radius = outer ? 6 + 2.16f * edge + .19f * Mth.sin(angle * 7) : 5.28f + .3f * Mth.sin(angle * 2);
                point(Mth.cos(angle) * radius, 0, Mth.sin(angle) * radius, BLACK);
            }
        }
    }
}
