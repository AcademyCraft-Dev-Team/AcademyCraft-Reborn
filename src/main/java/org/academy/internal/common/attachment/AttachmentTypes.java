package org.academy.internal.common.attachment;

import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.academy.api.common.ability.AbilityActorState;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.internal.client.renderer.entity.layers.quantum.QuantumData;
import org.academy.internal.common.ability.accelerator.reflection.VectorHealthSnapshot;
import org.academy.internal.common.ability.accelerator.reflection.compat.VectorProjectileRedirectData;
import org.academy.internal.common.ability.accelerator.flight.WingFlightPose;
import org.academy.internal.common.ability.darkmatter.skills.lv5.SixWingFlightState;
import org.academy.internal.common.ability.electromaster.skills.lv3.magneticweapon.MagneticWeapon;
import org.academy.internal.common.ability.electromaster.skills.lv4.IronSandArsenal;
import org.academy.internal.common.ability.electromaster.skills.lv4.Railgun;
import org.academy.internal.common.ability.electromaster.skills.lv5.ForcedEvolution;
import org.academy.internal.common.ability.teleport.effect.NeedleDamage;
import org.academy.internal.common.ability.teleport.effect.TeleportedItems;
import org.academy.internal.common.erosion.ErodedBlocks;
import org.academy.internal.common.erosion.ErosionFragment;
import org.academy.internal.common.erosion.ZombieErosion;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.common.world.level.block.entity.RealShapingOrigins;
import org.academy.internal.common.world.level.levelgen.structure.ImaginaryDistrictFragmentChunk;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import static org.academy.AcademyCraft.MOD_ID;

public final class AttachmentTypes {
    public static final DeferredRegister<AttachmentType<?>> REGISTER = DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, MOD_ID);
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<List<TeleportedItems.Deposit>>> TELEPORTED_ITEMS =
            REGISTER.register("teleported_items", () -> AttachmentType.<List<TeleportedItems.Deposit>>builder(() -> List.of())
                    .serialize(TeleportedItems.Deposit.CODEC.listOf(0, TeleportedItems.MAX_STACKS).fieldOf("items")).build());
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<NeedleDamage.Progress>> NEEDLE_PROGRESS =
            REGISTER.register("needle_progress", () -> AttachmentType.builder(() -> NeedleDamage.Progress.EMPTY)
                    .serialize(NeedleDamage.Progress.CODEC).build());
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<MaterialGrid>> LIVING_EROSION =
            REGISTER.register("living_erosion", () -> AttachmentType.builder(() -> MaterialGrid.FULL)
                    .serialize(MaterialGrid.CODEC.fieldOf("solid"))
                    .sync(ByteBufCodecs.fromCodec(MaterialGrid.CODEC)).build());
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Map<ZombieErosion.Part, MaterialGrid>>> ZOMBIE_EROSION =
            REGISTER.register("zombie_erosion", () -> AttachmentType.<Map<ZombieErosion.Part, MaterialGrid>>builder(Map::of)
                    .serialize(ZombieErosion.CODEC.fieldOf("parts"))
                    .sync(ByteBufCodecs.fromCodec(ZombieErosion.CODEC)).build());
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<List<ErosionFragment.Piece>>> FRAGMENT_PIECES =
            REGISTER.register("erosion_fragment_pieces", () -> AttachmentType.<List<ErosionFragment.Piece>>builder(() -> List.of())
                    .serialize(ErosionFragment.Piece.CODEC.listOf(0, 64).fieldOf("pieces"))
                    .sync(ByteBufCodecs.fromCodecWithRegistries(ErosionFragment.Piece.CODEC.listOf(0, 64))).build());
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<ErodedBlocks.ChunkData>> ERODED_CELLS =
            REGISTER.register("eroded_cells", () -> AttachmentType.builder(() -> ErodedBlocks.ChunkData.EMPTY)
                    .serialize(ErodedBlocks.ChunkData.CODEC.fieldOf("cells"))
                    .sync(ErodedBlocks.SYNC).build());
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Map<Long, RealShapingOrigins.Origin>>> REAL_SHAPES =
            REGISTER.register("real_shapes", () -> AttachmentType.<Map<Long, RealShapingOrigins.Origin>>builder(Map::of)
                    .serialize(RealShapingOrigins.CODEC.fieldOf("origins"))
                    .sync(ByteBufCodecs.fromCodec(RealShapingOrigins.CODEC)).build());
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Optional<ImaginaryDistrictFragmentChunk>>> IMAGINARY_DISTRICT_FRAGMENT =
            REGISTER.register("imaginary_district_fragment", () -> AttachmentType.<Optional<ImaginaryDistrictFragmentChunk>>builder(Optional::empty)
                    .serialize(ImaginaryDistrictFragmentChunk.CODEC.optionalFieldOf("fragment")).build());
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Set<BlockPos>>> IMAGINARY_DISTRICT_TEMPLATE_BLOCKS =
            REGISTER.register("imaginary_district_template_blocks", () -> AttachmentType.<Set<BlockPos>>builder(() -> Set.of())
                    .serialize(BlockPos.CODEC.listOf().xmap(Set::copyOf,
                            blocks -> blocks.stream().sorted().toList()).fieldOf("blocks")).build());
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Optional<AbilityActorState>>> ABILITY_ACTOR = REGISTER.register(
            "ability_actor", () -> AttachmentType.<Optional<AbilityActorState>>builder(Optional::empty)
                    .serialize(AbilityActorState.CODEC.optionalFieldOf("state")).build());
    /** Display-only projection, synchronized to tracking clients and never copied on death. */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Float>> TRUE_HEALTH_CEILING = REGISTER.register(
            "true_health_ceiling", () -> AttachmentType.builder(() -> -1.0f).sync(ByteBufCodecs.FLOAT).build());
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Float>> VECTOR_PROTECTED_HEALTH = REGISTER.register(
            "vector_protected_health", () -> AttachmentType.builder(() -> -1.0f)
                    .sync((holder, observer) -> holder != observer, ByteBufCodecs.FLOAT).build());
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<VectorHealthSnapshot>> VECTOR_OWNER_HEALTH = REGISTER.register(
            "vector_owner_health", () -> AttachmentType.builder(() -> VectorHealthSnapshot.EMPTY)
                    .sync(VectorHealthSnapshot.SYNC).build());
    public static final Supplier<Boolean> DEFAULT_FALSE = () -> false;
    public static final Supplier<Boolean> DEFAULT_TRUE = () -> true;
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<List<String>>> REMOVED_PLAYER_TAGS =
            REGISTER.register("removed_player_tags", () -> AttachmentType.builder(() -> List.<String>of())
                    .serialize(Codec.STRING.listOf(0, Entity.MAX_ENTITY_TAG_COUNT).fieldOf("tags"))
                    .copyOnDeath().build());

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Boolean>> IMAGINARY_DISTRICT_PERCEPTION =
            REGISTER.register("imaginary_district_perception", () -> AttachmentType.builder(DEFAULT_FALSE)
                    .serialize(Codec.BOOL.fieldOf("perception")).copyOnDeath()
                    .sync((holder, player) -> holder == player || holder instanceof MisakaSisterEntity, ByteBufCodecs.BOOL).build());
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Boolean>> FRIENDLY_FIRE_ENABLED = REGISTER.register(
            "friendly_fire_enabled",
            () -> AttachmentType
                    .builder(DEFAULT_TRUE)
                    .serialize(Codec.BOOL.fieldOf("enabled"))
                    .copyOnDeath()
                    .sync(ByteBufCodecs.BOOL)
                    .build()
    );
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Boolean>> PVP_ENABLED = REGISTER.register(
            "pvp_enabled",
            () -> AttachmentType
                    .builder(DEFAULT_TRUE)
                    .serialize(Codec.BOOL.fieldOf("enabled"))
                    .copyOnDeath()
                    .sync(ByteBufCodecs.BOOL)
                    .build()
    );
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Boolean>> DESTROY_BLOCKS_ENABLED = REGISTER.register(
            "destroy_blocks_enabled",
            () -> AttachmentType
                    .builder(DEFAULT_TRUE)
                    .serialize(Codec.BOOL.fieldOf("enabled"))
                    .copyOnDeath()
                    .sync(ByteBufCodecs.BOOL)
                    .build()
    );
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Map<String, Boolean>>> SKILL_DESTROY_BLOCKS_ENABLED = REGISTER.register(
            "skill_destroy_blocks_enabled",
            () -> AttachmentType
                    .<Map<String, Boolean>>builder(() -> new HashMap<>())
                    .serialize(Codec.unboundedMap(Codec.STRING, Codec.BOOL).fieldOf("skills"))
                    .copyOnDeath()
                    .sync(ByteBufCodecs.map(HashMap::new, ByteBufCodecs.STRING_UTF8, ByteBufCodecs.BOOL))
                    .build()
    );
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Map<String, Boolean>>> SKILL_PROFICIENCY_OPTIONS = REGISTER.register(
            "skill_proficiency_options",
            () -> AttachmentType
                    .<Map<String, Boolean>>builder(() -> new HashMap<>())
                    .serialize(Codec.unboundedMap(Codec.STRING, Codec.BOOL).fieldOf("options"))
                    .copyOnDeath()
                    .sync(ByteBufCodecs.map(HashMap::new, ByteBufCodecs.STRING_UTF8, ByteBufCodecs.BOOL))
                    .build()
    );
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Map<String, Integer>>> SKILL_PROFICIENCY_MODES = REGISTER.register(
            "skill_proficiency_modes",
            () -> AttachmentType
                    .<Map<String, Integer>>builder(() -> new HashMap<>())
                    .serialize(Codec.unboundedMap(Codec.STRING, Codec.INT).fieldOf("modes"))
                    .copyOnDeath()
                    .sync(ByteBufCodecs.map(HashMap::new, ByteBufCodecs.STRING_UTF8, ByteBufCodecs.VAR_INT))
                    .build()
    );
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Boolean>> ACTIVATED_STORM_WING = REGISTER.register("activated_storm_wing",
            () -> AttachmentType
                    .builder(DEFAULT_FALSE)
                    .sync(ByteBufCodecs.BOOL)
                    .build()
    );
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Boolean>> ACTIVATED_BLACK_WING = REGISTER.register("activated_black_wing",
            () -> AttachmentType.builder(DEFAULT_FALSE).sync(ByteBufCodecs.BOOL).build()
    );
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Boolean>> ACTIVATED_WHITE_WING = REGISTER.register("activated_white_wing",
            () -> AttachmentType.builder(DEFAULT_FALSE).sync(ByteBufCodecs.BOOL).build()
    );
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Boolean>> ACTIVATED_PLATINUM_WING = REGISTER.register("activated_platinum_wing",
            () -> AttachmentType.builder(DEFAULT_FALSE).sync(ByteBufCodecs.BOOL).build()
    );
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<WingFlightPose.Pose>> WING_FLIGHT_POSE = REGISTER.register("wing_flight_pose",
            () -> AttachmentType.builder(() -> WingFlightPose.Pose.IDLE)
                    .sync(WingFlightPose.Pose.STREAM_CODEC)
                    .build()
    );
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Boolean>> CROSSING_THE_ABYSS_ACTIVE = REGISTER.register("crossing_the_abyss_active",
            () -> AttachmentType.builder(DEFAULT_FALSE).sync(ByteBufCodecs.BOOL).build()
    );
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Boolean>> MAGNETIC_LEVITATION_REQUESTED = REGISTER.register(
            "magnetic_levitation_requested", () -> AttachmentType.builder(DEFAULT_FALSE).sync(ByteBufCodecs.BOOL).build());
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Boolean>> MAGNETIC_LEVITATION_ACTIVE = REGISTER.register(
            "magnetic_levitation_active", () -> AttachmentType.builder(DEFAULT_FALSE).sync(ByteBufCodecs.BOOL).build());
    /** Requested but currently without a field: still steerable and sinking, not yet released. */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Boolean>> MAGNETIC_LEVITATION_DEGRADED = REGISTER.register(
            "magnetic_levitation_degraded", () -> AttachmentType.builder(DEFAULT_FALSE).sync(ByteBufCodecs.BOOL).build());
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Boolean>> MAGNET_MANIPULATION_ACTIVE = REGISTER.register(
            "magnet_manipulation_active",
            () -> AttachmentType.builder(DEFAULT_FALSE).sync(ByteBufCodecs.BOOL).build()
    );
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Boolean>> KINETIC_BLOCK_BREAK_ENABLED = REGISTER.register(
            "kinetic_shockwave_enabled",
            () -> AttachmentType
                    .builder(DEFAULT_FALSE)
                    .serialize(Codec.BOOL.fieldOf("enabled"))
                    .sync(ByteBufCodecs.BOOL)
                    .build()
    );
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Boolean>> KINETIC_BLOCK_DROPS_ENABLED = REGISTER.register(
            "kinetic_block_drops_enabled",
            () -> AttachmentType
                    .builder(DEFAULT_TRUE)
                    .serialize(Codec.BOOL.fieldOf("enabled"))
                    .copyOnDeath()
                    .sync(ByteBufCodecs.BOOL)
                    .build()
    );
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Integer>> KINETIC_IMPACT_LEVEL = REGISTER.register(
            "kinetic_impact_level",
            () -> AttachmentType
                    .builder(() -> 1)
                    .serialize(Codec.INT.fieldOf("level"))
                    .sync(ByteBufCodecs.VAR_INT)
                    .build()
    );
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Boolean>> LIGHT_SHIELD_ACTIVE = REGISTER.register(
            "light_shield_active",
            () -> AttachmentType
                    .builder(DEFAULT_FALSE)
                    .sync(ByteBufCodecs.BOOL)
                    .build()
    );
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Integer>> COORDINATED_TARGET =
            REGISTER.register("coordinated_target", () -> AttachmentType.builder(() -> -1)
                    .sync((holder, player) -> holder == player, ByteBufCodecs.VAR_INT).build());

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Boolean>> DARKMATTER_SIX_WINGS = REGISTER.register("darkmatter_six_wings",
            () -> AttachmentType
                    .builder(DEFAULT_FALSE)
                    .sync(ByteBufCodecs.BOOL)
                    .build()
    );
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<SixWingFlightState>> SIX_WING_FLIGHT =
            REGISTER.register("six_wing_flight", () -> AttachmentType.builder(() -> SixWingFlightState.GROUND)
                    .sync(ByteBufCodecs.idMapper(i -> SixWingFlightState.values()[i], Enum::ordinal)).build());
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Railgun.Data>> RAILGUN_DATA = REGISTER.register("railgun_data",
            () -> AttachmentType
                    .builder(Railgun.Data::getDefault)
                    .sync(Railgun.Data.CODEC)
                    .build()
    );
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<MagneticWeapon.Data>> MAGNETIC_WEAPON_DATA = REGISTER.register(
            "magnetic_weapon_data",
            () -> AttachmentType.builder(() -> MagneticWeapon.Data.DEFAULT)
                    .sync(MagneticWeapon.Data.CODEC)
                    .build()
    );
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<ForcedEvolution.State>> FORCED_EVOLUTION_STATE = REGISTER.register(
            "forced_evolution_state", () -> AttachmentType.builder(() -> ForcedEvolution.State.OFF)
                    .sync(ForcedEvolution.State.CODEC).build());
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Long>> FORCED_EVOLUTION_COOLDOWN = REGISTER.register(
            "forced_evolution_cooldown", () -> AttachmentType.builder(() -> 0L)
                    .serialize(Codec.LONG.fieldOf("until")).copyOnDeath().build());
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<IronSandArsenal.Data>> IRON_SAND_DATA = REGISTER.register(
            "iron_sand_data",
            () -> AttachmentType.builder(() -> IronSandArsenal.Data.DEFAULT)
                    .sync(IronSandArsenal.Data.CODEC)
                    .build()
    );
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<QuantumData>> QUANTUM_DATA = REGISTER.register(
            "quantum_data",
            () -> AttachmentType
                    .builder(QuantumData::getDefault)
                    .sync(QuantumData.CODEC)
                    .build()
    );
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Float>> SP_REDUCTION_RATE = REGISTER.register(
            "sp_reduction_rate",
            () -> AttachmentType
                    .builder(() -> 1.0f)
                    .sync(ByteBufCodecs.FLOAT)
                    .build()
    );
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Boolean>> VECTOR_REFLECTED_PROJECTILE = REGISTER.register(
            "vector_reflected_projectile",
            () -> AttachmentType
                    .builder(DEFAULT_FALSE)
                    .sync(ByteBufCodecs.BOOL)
                    .build()
    );
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<VectorProjectileRedirectData>> VECTOR_PROJECTILE_REDIRECT = REGISTER.register(
            "vector_projectile_redirect",
            () -> AttachmentType
                    .builder(VectorProjectileRedirectData::none)
                    .build()
    );
}
