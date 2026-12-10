package org.academy.internal.client.validation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.geometry.MaterialGrid;
import org.academy.api.server.ability.meltdowner.BeamMeltEffects;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.ability.meltdowner.skills.lv4.ParticleWaveCannon;
import org.academy.internal.common.world.damagesource.DestroyBlocksSetting;
import org.academy.internal.common.erosion.*;
import org.academy.mixin.common.AbstractArrowVectorAccessor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Set;

/** Integrated client fixture: authority, real arrow motion, tracking, mesh and detached-body publication. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class BeamErosionSmoke {
    private static final boolean ENABLED = "smoke".equals(System.getenv("ACADEMY_BEAM_EROSION_TEST"));
    private static volatile boolean ready, armed, done, seen;
    private static final ErosionSceneGate worldScene = new ErosionSceneGate(), targetScene = new ErosionSceneGate();
    private static volatile BlockPos prepared;
    private static volatile Path directory;
    private static volatile BlockPos wall;
    private static volatile int zombieId;
    private static int ticks, frames;
    private static Arrow arrow;
    private static Zombie zombie;
    private static BlockPos joint, pinned, single, sample;
    private static BlockPos slabJoint;
    private static Arrow slabBore, slabGap, slabRim;
    private static net.minecraft.world.entity.monster.Creeper pulseTarget;
    private static org.academy.internal.common.world.entity.skill.HighSpeedElectronBeam pulse;
    private static BlockPos pulseWall;
    private static BlockPos cannonWall;
    private static BlockPos cannonCenter;
    private static int cannonStart;
    private static volatile boolean cannonStopped;
    private static volatile int coolingFrame;
    private static boolean capturing;
    private static int stableFrames, clockStage;
    private static volatile boolean checkedRecovery;
    private static long repairAt;
    private static Vec3 boreRay;
    private static BlockPos reloadProbe;
    private static BlockPos occupiedProbe;
    private static Vec3 positionBeforeProbe;

    @SubscribeEvent public static void client(ClientTickEvent.Post event) {
        if (!ENABLED) return;
        var mc = Minecraft.getInstance();
        BeamErosionLoad.enterFixture(mc);
        directory = mc.gameDirectory.toPath();
        if (cannonWall != null && mc.level != null && coolingFrame < 3 && !capturing) {
            var cell = ErodedBlocks.at(mc.level, cannonWall);
            int threshold = switch (coolingFrame) { case 0 -> 0; case 1 -> 1200; default -> 2400; };
            if (cell != null && cannonStopped && mc.level.getGameTime() - cell.solid().heat().lastTick() >= threshold
                    && ++stableFrames >= 8) {
                var parts = new ArrayList<BlockStateModelPart>();
                mc.getModelManager().getBlockStateModelSet().get(cell.state()).collectParts(mc.level, cannonWall,
                        cell.state(), net.minecraft.util.RandomSource.create(0), parts);
                int glow = parts.stream().flatMap(part -> part.getQuads(null).stream())
                        .mapToInt(quad -> quad.materialInfo().lightEmission()).max().orElse(-1);
                if (!(coolingFrame == 0 ? glow >= 13 : coolingFrame == 1 ? glow > 0 && glow < 13 : glow == 0)) {
                    finish("FAIL thermal stage " + coolingFrame + " emission " + glow);
                    return;
                }
                String name = switch (coolingFrame) { case 0 -> "cannon-hot.png"; case 1 -> "cannon-ember.png"; default -> "cannon-char.png"; };
                if (coolingFrame == 2) {
                    try { OtherEntityErosionSmoke.verifyCold(mc); }
                    catch (RuntimeException failure) { finish("FAIL cold entities " + failure); return; }
                }
                capturing = true;
                Screenshot.grab(mc.gameDirectory, name, mc.gameRenderer.mainRenderTarget(), 1, ignored -> {
                    coolingFrame++;
                    stableFrames = 0;
                    capturing = false;
                });
            }
        }
        if (!done && checkedRecovery && ErodedBlocks.at(mc.level, cannonWall) == null) {
            try {
                var healed = (Zombie)mc.level.getEntity(zombieId);
                if (healed.hasData(AttachmentTypes.ZOMBIE_EROSION) || !OtherEntityErosionSmoke.restored(mc)) return;
                var snapshot = org.academy.api.client.render.entitycut.EntityVisualSnapshots.capture(healed,1).orElseThrow();
                require(covers(snapshot,0,1.15), "healed zombie mesh");
                require(wallSolid(mc.level), "healed client collision");
                if (!capturing && ++stableFrames >= 8) {
                    capturing = true;
                    Screenshot.grab(mc.gameDirectory,"cannon-restored.png",mc.gameRenderer.mainRenderTarget(),1,
                            ignored -> finish("PASS"));
                }
            } catch (RuntimeException failure) { finish("FAIL client repair " + failure); }
        }
        if (mc.level != null && mc.player != null) {
            if (!ready) ready = worldScene.ready(mc, mc.player.blockPosition(), true);
            var target = prepared;
            if (!armed && target != null && targetScene.ready(mc, target,
                    mc.player.position().distanceToSqr(Vec3.atCenterOf(target)) < 64
                    && mc.level.getBlockState(target).is(Blocks.STONE)
                    && mc.level.getBlockState(target.below(3)).is(Blocks.SMOOTH_STONE))) {
                AcademyCraft.LOGGER.info("Erosion smoke armed at the rendered target");
                armed = true;
            }
            if (!seen && wall != null && zombieId != 0 && ErodedBlocks.at(mc.level,wall) != null
                    && mc.level.getEntity(zombieId) instanceof Zombie z && z.hasData(AttachmentTypes.ZOMBIE_EROSION)
                    && ++frames > 25) {
                var snapshot = org.academy.api.client.render.entitycut.EntityVisualSnapshots.capture(z,1);
                if (snapshot.isEmpty()) return;
                if (covers(snapshot.get(),0,1.15) || !covers(snapshot.get(),.23,1.15)) {
                    finish("FAIL client rendered torso does not match the open axis and solid rim");
                    return;
                }
                if (!slabMesh(mc, wall.west(), false) || !slabMesh(mc, wall.west().above(), true)) {
                    finish("FAIL client slab mesh has a filled bore, missing rim or incorrect height");
                    return;
                }
                if (!StairErosionChecks.mesh(mc, wall.west(2))) {
                    finish("FAIL client stair mesh, tread UVs or bore");
                    return;
                }
                try { verifyClientPick(mc); }
                catch (RuntimeException failure) { finish("FAIL client crosshair " + failure); return; }
                var parts = new ArrayList<BlockStateModelPart>();
                var state = mc.level.getBlockState(wall);
                mc.getModelManager().getBlockStateModelSet().get(state).collectParts(mc.level, wall, state,
                        net.minecraft.util.RandomSource.create(0), parts);
                var surfaces = parts.stream().flatMap(part -> part.getQuads(null).stream()).toList();
                if (surfaces.stream().noneMatch(q -> q.materialInfo().lightEmission() > 0)
                        || surfaces.stream().map(q -> q.materialInfo().sprite()).distinct().count() < 2) {
                    finish("FAIL missing original, carbonized or emissive bore material");
                    return;
                }
                Screenshot.grab(mc.gameDirectory,"erosion.png",mc.gameRenderer.mainRenderTarget(),1, _ -> seen = true);
            }
        }
        if (done) mc.stop();
    }

    @SubscribeEvent public static void server(ServerTickEvent.Post event) {
        if (!ENABLED || !ready || done || event.getServer().getPlayerList().getPlayers().isEmpty()) return;
        var player = event.getServer().getPlayerList().getPlayers().getFirst();
        var level = player.level();
        try {
            if (prepared == null) {
                wall = new BlockPos(player.getBlockX()+18, 205, player.getBlockZ()+7);
                player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                player.getAbilities().flying = true;
                player.onUpdateAbilities();
                player.teleportTo(level,wall.getX()+1.3,wall.getY()-1,wall.getZ()-3.8,Set.of(),0,1,true);
                player.setNoGravity(true);
                // Isolated air box with a floor to catch the separated bodies.
                for (var p : BlockPos.betweenClosed(wall.offset(-6,-3,-2),wall.offset(11,2,7))) {
                    level.setBlockAndUpdate(p,p.getY() == wall.getY()-3 ? Blocks.SMOOTH_STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
                }
                for (var p : BlockPos.betweenClosed(wall.offset(-2,-2,-6),wall.offset(4,-2,-3)))
                    level.setBlockAndUpdate(p,Blocks.SMOOTH_STONE.defaultBlockState());
                level.setBlockAndUpdate(wall,Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(wall.south(),Blocks.STONE.defaultBlockState());
                prepared = wall;
                return;
            }
            if (!armed) return;
            if (++ticks == 1) {
                var a = Vec3.atCenterOf(wall).add(0,0,-2);
                var b = a.add(0,0,5);
                BeamMeltEffects.perforate(level,player,a,b,3f/16,4);
                require(ErodedBlocks.at(level,wall) != null && ErodedBlocks.at(level,wall.south()) != null,"two preserved walls");
                require(level.clip(new ClipContext(a,b,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player)).getType() == HitResult.Type.MISS,"through bore");
                require(level.clip(new ClipContext(a.add(.3,0,0),b.add(.3,0,0),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player)).getType() == HitResult.Type.BLOCK,"solid rim");
                arrow = EntityTypes.ARROW.create(level,EntitySpawnReason.TRIGGERED);
                arrow.setPos(a); arrow.setNoGravity(true); arrow.setDeltaMovement(0,0,.8); level.addFreshEntity(arrow);
                joint = wall.offset(-3,0,3);
                pinned = wall.offset(-3,0,6);
                for (var root : java.util.List.of(joint,pinned)) {
                    level.setBlockAndUpdate(root.west(),Blocks.BEDROCK.defaultBlockState());
                    for (int x = 0; x < 3; x++) level.setBlockAndUpdate(root.east(x),Blocks.STONE.defaultBlockState());
                }
                level.setBlockAndUpdate(pinned.east(3),Blocks.BEDROCK.defaultBlockState());
                single = wall.offset(-4,0,1);
                level.setBlockAndUpdate(single, Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(single.west(), Blocks.BEDROCK.defaultBlockState());
                var legacy = new ErosionFragment.Piece(Vec3.ZERO, new Vec3(1,1,1), new org.joml.Quaternionf(),
                        Blocks.GOLD_BLOCK.defaultBlockState(), -1, MaterialGrid.FULL);
                require(ErosionFragment.spawn(level, Vec3.atLowerCornerOf(single.above()), java.util.List.of(legacy),
                        Vec3.ZERO, 0), "legacy terrain fixture spawned");
                sample = wall.offset(5,0,0);
                level.setBlockAndUpdate(sample,Blocks.OAK_PLANKS.defaultBlockState());
                setupSlabs(level, player);
                verifyMining(level, player);
                StairErosionChecks.setup(level, player, wall);
                OtherEntityErosionSmoke.setup(level, wall);
                zombie = EntityTypes.ZOMBIE.create(level,EntitySpawnReason.TRIGGERED);
                zombie.setPos(wall.getX()+2.5,wall.getY()-.72,wall.getZ()+.5);
                zombie.setNoAi(true); zombie.setNoGravity(true); zombie.setPersistenceRequired();
                zombie.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(180);
                zombie.setHealth(180);
                zombie.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, net.minecraft.world.item.Items.IRON_HELMET.getDefaultInstance());
                zombie.setYRot(180); zombie.yBodyRot = 180; zombie.setYHeadRot(180); level.addFreshEntity(zombie);
                zombieId = zombie.getId();
                setupPulse(level, player);
            }
            if (ticks == 8) {
                require(pulse.hasFired(), "charged beam entity fired");
                require(level.getBlockState(pulseWall).is(Blocks.STONE) && ErodedBlocks.at(level,pulseWall) != null,
                        "spawned beam perforated its wall");
                require(!pulseTarget.isAlive() && pulseTarget.hasData(AttachmentTypes.LIVING_EROSION),
                        "spawned beam's lethal hit perforated its target");
                require(ErodedBlocks.at(level,pulseWall.south(5)) == null && level.getBlockState(pulseWall.south(5)).is(Blocks.STONE),
                        "bedrock stopped the spawned beam");
            }
            if (ticks >= 3 && ticks < 19) {
                for (var root : java.util.List.of(joint,pinned,single)) {
                    var a = Vec3.atLowerCornerOf(root).add(.5,(ticks-2.5)/16.,-.1);
                    BeamMeltEffects.perforate(level,player,a,a.add(0,0,1.2),3f/16,4);
                }
                if (ticks < 11) {
                    var a = Vec3.atLowerCornerOf(slabJoint).add(.5, (ticks-2.5)/16., -.1);
                    BeamMeltEffects.perforate(level, player, a, a.add(0,0,1.2), 3f/16, 4);
                }
            }
            if (ticks == 5) {
                var chest = zombie.position().add(0,1.15,-2);
                cannon(level,player,chest,chest.add(0,0,4));
                require(zombie.isAlive() && zombie.getHealth()<180 && zombie.hasData(AttachmentTypes.ZOMBIE_EROSION),"living cannon hit");
                var box = zombie.getBoundingBox().inflate(1);
                require(ProjectileUtil.getEntityHitResult(level,arrow,chest,chest.add(0,0,4),box,e -> e == zombie,0) == null,"zombie bore");
                require(ProjectileUtil.getEntityHitResult(level,arrow,chest.add(.23,0,0),chest.add(.23,0,4),box,e -> e == zombie,0) != null,"zombie rim");
            }
            if (ticks == 16) {
                // Cross the raised left arm in the X direction, clear of the chest.
                var arm = zombie.position().add(-1,1.28,-.38);
                cannon(level,player,arm,arm.add(.85,0,0));
            }
            if (ticks >= 20 && ticks < 36) {
                int row = ticks-20;
                for (int col = 0; col < 8 && !level.getBlockState(sample).isAir(); col++) {
                    var a = Vec3.atLowerCornerOf(sample).add((col+.5)/8.,(row+.5)/16.,-.1);
                    BeamMeltEffects.perforate(level,player,a,a.add(0,0,1.2),3f/16,4);
                }
            }
            if (ticks == 20) {
                StairErosionChecks.arrows(wall.west(2));
                require(slabBore.getZ() > wall.getZ()+2, "arrow in slab bore stopped at "+(slabBore.getZ()-wall.getZ()));
                require(slabGap.getZ() > wall.getZ()+2, "arrow in slab gap stopped at "+(slabGap.getZ()-wall.getZ()));
                require(slabRim.getZ() < wall.getZ()+1 && ((AbstractArrowVectorAccessor)slabRim).academy$isInGround(),
                        "rim arrow failed to lodge at "+(slabRim.getZ()-wall.getZ()));
                require(level.getBlockState(slabJoint.east()).is(Blocks.SANDSTONE_SLAB)
                        && level.getBlockState(slabJoint.south()).is(Blocks.BIRCH_SLAB)
                        && level.getBlockState(slabJoint.east(2)).is(Blocks.BIRCH_STAIRS), "neighboring slabs and stairs stayed in world");
                require(arrow.getZ() > wall.getZ()+2,"moving arrow cleared two walls");
                require(level.getBlockState(joint.east()).is(Blocks.STONE) && level.getBlockState(pinned.east()).is(Blocks.STONE),
                        "neighboring stone stayed in world");
                var rim = ErodedBlocks.at(level, single).solid();
                require(rim.solid(0,8,8) && !rim.solid(15,8,8), "only unsupported half detached");
                int returned = level.getEntitiesOfClass(ItemEntity.class, new AABB(single).inflate(4)).stream()
                        .filter(item -> item.getItem().is(Blocks.GOLD_BLOCK.asItem())).mapToInt(item -> item.getItem().getCount()).sum();
                require(returned == 1, "legacy terrain returned its intact block once");
                var supported = ErodedBlocks.at(level, joint).solid();
                require(supported.solid(0,8,8) && supported.solid(15,8,8), "both supported halves stayed in world");
                var pieces = level.getEntitiesOfClass(ErosionFragment.class,new AABB(joint).inflate(6));
                require(pieces.stream().flatMap(f -> f.pieces().stream()).noneMatch(p -> !p.material().isAir()), "no terrain debris entity");
                require(pieces.stream().anyMatch(f -> f.pieces().stream().anyMatch(p -> p.bodyPart() >= 2)),"severed arm body");
            }
            if (ticks == 36) {
                require(level.getBlockState(sample).isAir(),"80 percent collapse");
                int drops = level.getEntitiesOfClass(ItemEntity.class,new AABB(sample).inflate(2)).stream()
                        .filter(item -> item.getItem().is(Blocks.OAK_PLANKS.asItem())).mapToInt(item -> item.getItem().getCount()).sum();
                require(drops == 1,"one loot settlement, observed "+drops);
                verifyBoreInteraction(level, player);
                collapseWetSlab(level, player);
                StairErosionChecks.collapse(level, player, wall.offset(9,0,1));
            }
            if (ticks == 37) {
                require(ErodedBlocks.at(level, occupiedProbe) != null && player.getBoundingBox().intersects(new AABB(occupiedProbe)),
                        "repair deferred while player occupies the bore");
                player.teleportTo(level, positionBeforeProbe.x, positionBeforeProbe.y, positionBeforeProbe.z, Set.of(),
                        player.getYRot(), player.getXRot(), true);
            }
            if (ticks == 58) require(ErodedBlocks.at(level, occupiedProbe) == null && level.getBlockState(occupiedProbe).is(Blocks.STONE),
                    "vacated bore repaired on retry");
            if (ticks > 45 && seen && cannonWall == null && OtherEntityErosionSmoke.verify(level, player, arrow))
                startCannon(level, player);
            if (cannonWall != null && !cannonStopped && (findCannonRim(level) || ticks >= cannonStart + 48)) {
                var stop = ParticleWaveCannon.StopPacket.INSTANCE;
                var actualBeams = level.getEntitiesOfClass(org.academy.internal.common.world.entity.skill.HighSpeedElectronBeam.class,
                        player.getBoundingBox().inflate(5)).stream().map(beam -> beam.position() + " dir=" + beam.getLookAngle()
                        + " length=" + beam.getBeamLength()).toList();
                stop.setPacketListener(player.connection);
                ParticleWaveCannon.Server.handleStop(stop);
                require(ErodedBlocks.at(level, cannonWall) != null, "held cannon missed " + cannonWall + " from " + player.position()
                        + " aim=" + player.getLookAngle() + " beams=" + actualBeams + " state=" + level.getBlockState(cannonWall)
                        + " cp=" + org.academy.api.server.ability.AbilitySystemServer.getSystem(player).getPlayerAvailableCP(player.getUUID()));
                require(level.getBlockState(cannonCenter).isAir(), "held cannon melted the central block");
                require(level.getBlockState(cannonCenter.south(2)).is(Blocks.BEDROCK), "held cannon stop");
                require(boreRay != null, "held cannon produced a through hole");
                cannonStopped = true;
            }
            if (coolingFrame > 0) verifyRecovery(level);
            if (ticks > 700) throw new IllegalStateException("timed out at cooling frame " + coolingFrame + ", repair stage " + clockStage);
        } catch (Throwable failure) {
            AcademyCraft.LOGGER.error("Beam erosion smoke failed on tick {}",ticks,failure);
            finish("FAIL "+ticks+" "+failure);
        }
    }

    private static void verifyRecovery(ServerLevel level) {
        var cell = ErodedBlocks.at(level, cannonWall);
        var clock = (net.minecraft.world.level.storage.ServerLevelData)level.getLevelData();
        if (clockStage == 0 && coolingFrame == 1) {
            repairAt = cell.repairAt();
            require(repairAt == cell.solid().heat().lastTick() + 6001, "five-minute deadline from last contact");
            require(boreRay != null && !wallSolid(level), "actual cannon bore transmitted the probe");
            reloadProbe = cannonWall.east(512);
            level.setBlockAndUpdate(reloadProbe, cell.state());
            ErodedBlocks.put(level, reloadProbe, cell);
            clock.setGameTime(cell.solid().heat().lastTick() + 1200);
            clockStage++;
        } else if (clockStage == 1 && coolingFrame == 2) {
            clock.setGameTime(cell.solid().heat().lastTick() + 2400);
            clockStage++;
        } else if (clockStage == 2 && coolingFrame == 3) {
            zombie.setHealth(zombie.getMaxHealth()-1);
            OtherEntityErosionSmoke.heal(level, false);
            clockStage++;
        } else if (clockStage == 3) {
            if (level.getChunkSource().getChunkNow(reloadProbe.getX() >> 4, reloadProbe.getZ() >> 4) != null) return;
            require(zombie.hasData(AttachmentTypes.ZOMBIE_EROSION), "partially healed zombie still perforated");
            OtherEntityErosionSmoke.heal(level, true);
            zombie.setHealth(zombie.getMaxHealth());
            clock.setGameTime(repairAt-2);
            clockStage++;
        } else if (clockStage == 4 && level.getGameTime() == repairAt-1) {
            require(cell != null && !wallSolid(level), "wall bore open at exactly five minutes, cell=" + (cell != null));
            require(!zombie.hasData(AttachmentTypes.ZOMBIE_EROSION), "full health cleared zombie erosion");
            var a = zombie.position().add(0,1.15,-2);
            require(ProjectileUtil.getEntityHitResult(level,arrow,a,a.add(0,0,4),zombie.getBoundingBox().inflate(1),
                    e -> e == zombie,0) != null, "healed zombie stopped the projectile");
            OtherEntityErosionSmoke.restored(level, arrow);
            clockStage++;
        } else if (clockStage == 5) {
            require(level.getGameTime() == repairAt && cell == null && wallSolid(level), "collision repaired the following tick");
            require(level.getBlockState(sample).isAir() && level.getBlockState(joint.east()).is(Blocks.STONE),
                    "only collapsed block stayed absent");
            var saved = level.getChunkAt(reloadProbe).getData(AttachmentTypes.ERODED_CELLS).cells().get(reloadProbe.asLong());
            require(saved != null && saved.repairAt() == repairAt, "unloaded chunk preserved its original deadline");
            clockStage++;
        } else if (clockStage == 6 && ErodedBlocks.at(level, reloadProbe) == null) {
            require(level.getBlockState(reloadProbe).is(Blocks.SMOOTH_STONE), "overdue reloaded block repaired");
            checkedRecovery = true;
            clockStage++;
        }
    }

    private static boolean wallSolid(net.minecraft.world.level.Level level) {
        var state = level.getBlockState(cannonWall);
        return state.is(Blocks.SMOOTH_STONE) && state.getCollisionShape(level,cannonWall)
                .clip(boreRay,boreRay.add(0,0,3),cannonWall) != null;
    }

    private static boolean findBore(ServerLevel level) {
        var cell = ErodedBlocks.at(level, cannonWall);
        if (cell == null) return false;
        for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) {
            boolean clear = true;
            for (int z = 0; z < 16; z++) clear &= !cell.solid().solid(x,y,z);
            if (clear) {
                boreRay = Vec3.atLowerCornerOf(cannonWall).add((x+.5)/16, (y+.5)/16, -1);
                return true;
            }
        }
        return false;
    }

    private static boolean findCannonRim(ServerLevel level) {
        if (!level.getBlockState(cannonCenter).isAir()) return false;
        for (var side : java.util.List.of(Direction.WEST, Direction.EAST, Direction.DOWN, Direction.UP)) {
            cannonWall = cannonCenter.relative(side);
            if (findBore(level)) return true;
        }
        return false;
    }

    private static void setupPulse(ServerLevel level, ServerPlayer player) {
        var skill = org.academy.internal.common.ability.Skills.SINGLE_HIGH_SPEED_ELECTRON_BEAM.get();
        var abilities = org.academy.api.server.ability.AbilitySystemServer.getSystem(player);
        abilities.setPlayerAbilityCategory(player.getUUID(), skill.getCategory());
        abilities.addPlayerSkill(player, skill.getKeyString());
        if (!skill.isEnabled(player)) abilities.toggleSkill(player.getUUID(), skill.getKeyString());
        pulseWall = wall.offset(10,0,0);
        level.setBlockAndUpdate(pulseWall, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pulseWall.south(4), Blocks.BEDROCK.defaultBlockState());
        level.setBlockAndUpdate(pulseWall.south(5), Blocks.STONE.defaultBlockState());
        var center = Vec3.atCenterOf(pulseWall);
        pulseTarget = EntityTypes.CREEPER.create(level, EntitySpawnReason.TRIGGERED);
        pulseTarget.setPos(center.add(0,-.8,2));
        pulseTarget.setNoAi(true);
        pulseTarget.setNoGravity(true);
        pulseTarget.setHealth(1);
        level.addFreshEntity(pulseTarget);
        pulse = new org.academy.internal.common.world.entity.skill.HighSpeedElectronBeam(
                org.academy.internal.common.world.entity.EntityTypes.HIGH_SPEED_ELECTRON_BEAM.get(), level);
        pulse.configure(player, skill, 12, 0, 1, false, true);
        pulse.setAttackDelayTicks(2);
        pulse.setBeamLength(9);
        pulse.setPos(center.add(0,0,-2));
        pulse.setNoGravity(true);
        level.addFreshEntity(pulse);
    }

    private static void startCannon(ServerLevel level, ServerPlayer player) {
        var skill = org.academy.internal.common.ability.Skills.PARTICLE_WAVE_CANNON.get();
        var system = org.academy.api.server.ability.AbilitySystemServer.getSystem(player);
        var id = player.getUUID();
        system.setPlayerLevel(id, 4);
        system.setPlayerBaseMaxCP(id, 1000);
        system.setPlayerAvailableCP(id, 1000);
        system.addPlayerSkill(player, skill.getKeyString());
        if (!skill.isEnabled(player)) system.toggleSkill(id, skill.getKeyString());
        DestroyBlocksSetting.setDestroyBlocksEnabled(player, true);
        DestroyBlocksSetting.setSkillDestroyBlocksEnabled(player, skill, true);
        require(skill.isEnabled(player) && DestroyBlocksSetting.canDestroyBlocks(player, skill), "held cannon fixture admission");
        var pos = wall.offset(13,0,1);
        for (var p : BlockPos.betweenClosed(pos.offset(-1,-2,0),pos.offset(1,1,0)))
            level.setBlockAndUpdate(p,p.getY() == pos.getY()-2 ? Blocks.BEDROCK.defaultBlockState() : Blocks.SMOOTH_STONE.defaultBlockState());
        level.setBlockAndUpdate(pos.north(), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos.south(2), Blocks.BEDROCK.defaultBlockState());
        level.setBlockAndUpdate(pos.north(3).below(2), Blocks.STONE.defaultBlockState());
        player.setDeltaMovement(Vec3.ZERO);
        player.teleportTo(level, pos.getX()+.85, pos.getY()-.82, pos.getZ()-2.6, Set.of(), 0, 0, true);
        var packet = ParticleWaveCannon.StartPacket.INSTANCE;
        packet.setPacketListener(player.connection);
        ParticleWaveCannon.Server.handleStart(packet);
        cannonStart = ticks;
        cannonCenter = pos;
        cannonWall = pos;
    }

    private static void verifyClientPick(Minecraft mc) {
        var local = mc.player;
        var previous = local.position();
        var pitch = local.getXRot();
        var keys = local.input.keyPresses;
        try {
            local.setPos(single.getX() + .85, single.getY() + .5 - local.getEyeHeight(), single.getZ() + .5);
            local.setXRot(-90);
            local.input.keyPresses = net.minecraft.world.entity.player.Input.EMPTY;
            require(local.raycastHitResult(1, local).getType() == HitResult.Type.MISS, "unobstructed sky from inside cut");
            local.input.keyPresses = new net.minecraft.world.entity.player.Input(false, false, false, false, false, true, false);
            require(local.raycastHitResult(1, local) instanceof net.minecraft.world.phys.BlockHitResult hit
                    && hit.getType() == HitResult.Type.BLOCK && single.equals(hit.getBlockPos()), "sneak selected the host rim");
            local.setPos(single.getX() + .85, single.getY() + .5, single.getZ() + .5);
            require(local.raycastHitResult(1, local) instanceof net.minecraft.world.phys.BlockHitResult hit
                    && hit.getType() == HitResult.Type.BLOCK && single.equals(hit.getBlockPos()), "sneak selected the rim at the feet");
        } finally {
            local.input.keyPresses = keys;
            local.setXRot(pitch);
            local.setPos(previous);
        }
    }

    private static void verifyBoreInteraction(ServerLevel level, ServerPlayer player) {
        var pos = wall.offset(-5, 0, -1);
        var state = Blocks.STONE.defaultBlockState();
        level.setBlockAndUpdate(pos, state);
        var solid = MaterialGrid.FULL.subtract(MaterialGrid.box(2, 0, 2, 14, 16, 14));
        ErodedBlocks.put(level, pos, new ErodedBlocks.Cell(state, solid, MaterialGrid.VOLUME-solid.count()));
        var eye = Vec3.atCenterOf(pos);
        var floor = pos.below(2);
        level.setBlockAndUpdate(floor, Blocks.SMOOTH_STONE.defaultBlockState());
        require(!state.isViewBlocking(level, pos) && !state.isSuffocating(level.getChunkAt(pos), pos), "occupied bore visibility");
        require(level.noCollision(player, AABB.ofSize(eye, .6, .9, .6)), "player fits in bore");
        var through = level.clip(new ClipContext(eye,eye.add(0,-3,0),ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player));
        require(through.getBlockPos().equals(floor), "external interaction from inside bore");
        var side = level.clip(new ClipContext(eye,eye.add(2,0,0),ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player));
        require(side.getBlockPos().equals(pos) && player.gameMode.destroyBlock(pos) && level.getBlockState(pos).isAir(),
                "player can pick and break wall from inside bore");
        occupiedProbe = pos.above();
        level.setBlockAndUpdate(occupiedProbe, state);
        ErodedBlocks.put(level, occupiedProbe, new ErodedBlocks.Cell(state, solid, MaterialGrid.VOLUME-solid.count(),
                MaterialGrid.EMPTY, MaterialGrid.VOLUME, level.getGameTime() + 1));
        positionBeforeProbe = player.position();
        player.teleportTo(level, eye.x, occupiedProbe.getY(), eye.z, Set.of(), player.getYRot(), player.getXRot(), true);
    }

    private static void setupSlabs(ServerLevel level, ServerPlayer player) {
        for (boolean upper : new boolean[]{false, true}) {
            var pos = upper ? wall.west().above() : wall.west();
            var state = Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, upper ? SlabType.TOP : SlabType.BOTTOM);
            level.setBlockAndUpdate(pos, state);
            var axis = Vec3.atLowerCornerOf(pos).add(.5, upper ? .75 : .25, -1);
            var gap = axis.add(0, upper ? -.5 : .5, 0);
            BeamMeltEffects.perforate(level, player, gap, gap.add(0,0,2.5), 3f/16, 4);
            require(ErodedBlocks.at(level,pos) == null && level.getBlockState(pos) == state, "beam cleared slab's existing gap");
            BeamMeltEffects.perforate(level, player, axis, axis.add(0,0,2.5), 3f/16, 4);
            var cell = ErodedBlocks.at(level,pos);
            require(cell != null && cell.melted() == 512 && cell.solid().count() == 1536, "half slab lost one bore");
            if (!upper) {
                slabBore = launchArrow(level, axis);
                slabGap = launchArrow(level, gap);
                slabRim = launchArrow(level, axis.add(.32, 0, 0));
            }
        }
        var merge = wall.offset(8,0,0);
        var single = Blocks.OAK_SLAB.defaultBlockState();
        level.setBlockAndUpdate(merge, single);
        var axis = Vec3.atLowerCornerOf(merge).add(.5,.25,-.1);
        BeamMeltEffects.perforate(level,player,axis,axis.add(0,0,1.2),3f/16,4);
        level.setBlockAndUpdate(merge, single.setValue(SlabBlock.WATERLOGGED,true));
        require(ErodedBlocks.at(level,merge).melted() == 512, "waterlogging preserved the hole");
        var doubled = single.setValue(SlabBlock.TYPE,SlabType.DOUBLE);
        level.setBlockAndUpdate(merge,doubled);
        var merged = ErodedBlocks.at(level,merge);
        require(merged.state() == doubled && merged.melted() == 512 && merged.solid().count() == 3584
                && !merged.solid().solid(8,4,8) && merged.solid().solid(8,12,8), "stacked slab kept the lower hole");
        require(!new ErodedBlocks.Cell(single, MaterialGrid.EMPTY, 1638).collapses()
                && new ErodedBlocks.Cell(single, MaterialGrid.EMPTY, 1639).collapses()
                && !new ErodedBlocks.Cell(doubled, MaterialGrid.EMPTY, 3276).collapses()
                && new ErodedBlocks.Cell(doubled, MaterialGrid.EMPTY, 3277).collapses(), "exact slab thresholds");
        slabJoint = wall.offset(4,0,4);
        level.setBlockAndUpdate(slabJoint.west(), Blocks.BEDROCK.defaultBlockState());
        level.setBlockAndUpdate(slabJoint,single);
        level.setBlockAndUpdate(slabJoint.east(),Blocks.SANDSTONE_SLAB.defaultBlockState());
        level.setBlockAndUpdate(slabJoint.east(2),Blocks.BIRCH_STAIRS.defaultBlockState());
        level.setBlockAndUpdate(slabJoint.south(),Blocks.BIRCH_SLAB.defaultBlockState().setValue(SlabBlock.TYPE,SlabType.TOP));
    }

    private static void verifyMining(ServerLevel level, ServerPlayer player) {
        var pos = wall.offset(-5, 2, 4);
        level.setBlockAndUpdate(pos, Blocks.OAK_PLANKS.defaultBlockState());
        level.setBlockAndUpdate(pos.south(), Blocks.OAK_PLANKS.defaultBlockState());
        level.setBlockAndUpdate(pos.south(2), Blocks.BEDROCK.defaultBlockState());
        var start = Vec3.atCenterOf(pos).add(0,0,-1);
        BeamMeltEffects.perforate(level,player,start,start.add(0,0,1.6),.125f,4);
        require(ErodedBlocks.at(level,pos) != null, "mining target has a pre-existing cut");
        var segment = new org.academy.internal.common.ability.shared.linear.LinearSegment(start,start.add(0,0,4));
        org.academy.internal.common.ability.meltdowner.skills.lv2.MiningBeam.executeMiningSegment(
                level,segment,.35f,true,player,player);
        require(level.getBlockState(pos.south()).is(Blocks.OAK_PLANKS), "simulated mining preserved blocks");
        org.academy.internal.common.ability.meltdowner.skills.lv2.MiningBeam.executeMiningSegment(
                level,segment,.35f,false,player,player);
        require(level.getBlockState(pos).isAir() && level.getBlockState(pos.south()).isAir()
                && ErodedBlocks.at(level,pos) == null && level.getBlockState(pos.south(2)).is(Blocks.BEDROCK), "whole-block mining");
        int drops = level.getEntitiesOfClass(ItemEntity.class,new AABB(pos).inflate(2)).stream()
                .filter(item -> item.getItem().is(Blocks.OAK_PLANKS.asItem())).mapToInt(item -> item.getItem().getCount()).sum();
        require(drops == 2, "mining yielded exactly one drop per block");
    }

    private static Arrow launchArrow(ServerLevel level, Vec3 from) {
        var shot = EntityTypes.ARROW.create(level,EntitySpawnReason.TRIGGERED);
        shot.setPos(from);
        shot.setNoGravity(true);
        shot.setDeltaMovement(0,0,.8);
        level.addFreshEntity(shot);
        return shot;
    }

    private static void collapseWetSlab(ServerLevel level, ServerPlayer player) {
        var wetSample = wall.offset(9,0,5);
        var state = Blocks.SPRUCE_SLAB.defaultBlockState().setValue(SlabBlock.WATERLOGGED,true);
        level.setBlockAndUpdate(wetSample,state);
        var expected = MaterialGrid.box(0,0,0,16,8,16);
        for (int x = 0; x < 16; x++) for (int y = 0; y < 8; y++) {
            var a = new Vec3((x+.5)/16., (y+.5)/16., -.1);
            var b = a.add(0,0,1.2);
            expected = expected.carve(a,b,3f/16,MaterialGrid.UNIT);
            var origin = Vec3.atLowerCornerOf(wetSample);
            BeamMeltEffects.perforate(level,player,a.add(origin),b.add(origin),3f/16,4);
            if (2048 - expected.count() >= 1639) {
                require(level.getBlockState(wetSample).is(Blocks.WATER) && ErodedBlocks.at(level,wetSample) == null,
                        "wet slab collapsed at its material threshold and retained water");
                int drops = level.getEntitiesOfClass(ItemEntity.class,new AABB(wetSample).inflate(1)).stream()
                        .filter(i -> i.getItem().is(Blocks.SPRUCE_SLAB.asItem())).mapToInt(i -> i.getItem().getCount()).sum();
                require(drops == 1, "one wet slab item");
                return;
            }
            require(level.getBlockState(wetSample) == state && ErodedBlocks.at(level,wetSample).solid().count() == expected.count(),
                    "wet slab stayed in place below threshold");
        }
        throw new IllegalStateException("wet slab threshold was never reached");
    }

    private static boolean slabMesh(Minecraft mc, BlockPos pos, boolean upper) {
        var state = mc.level.getBlockState(pos);
        var parts = new ArrayList<BlockStateModelPart>();
        mc.getModelManager().getBlockStateModelSet().get(state).collectParts(mc.level, pos, state,
                net.minecraft.util.RandomSource.create(0), parts);
        float axis = upper ? .75f : .25f;
        boolean rim = false;
        for (var part : parts) for (var quad : part.getQuads(null)) {
            var a = quad.position0();
            var c = quad.position2();
            float y0 = Math.min(a.y(),c.y()), y1 = Math.max(a.y(),c.y());
            if (upper ? y0 < .5f : y1 > .5f) return false;
            if (quad.direction() != Direction.NORTH || axis <= y0 || axis >= y1) continue;
            float x0 = Math.min(a.x(),c.x()), x1 = Math.max(a.x(),c.x());
            if (x0 < .51f && x1 > .51f) return false;
            if (x0 < .82f && x1 > .82f) rim = true;
        }
        return rim;
    }
    private static void require(boolean condition,String message) {
        if (!condition) throw new IllegalStateException(message);
    }
    static boolean covers(org.academy.api.client.render.entitycut.EntityVisualSnapshot snapshot,double x,double y) {
        for (var tri : snapshot.mesh().triangles()) {
            var a = tri.a().position(); var b = tri.b().position(); var c = tri.c().position();
            var ab = b.subtract(a); var ac = c.subtract(a);
            double area = ab.x*ac.y-ab.y*ac.x;
            if (Math.abs(area)<1e-8) continue;
            double u = ((x-a.x)*ac.y-(y-a.y)*ac.x)/area;
            double v = (ab.x*(y-a.y)-ab.y*(x-a.x))/area;
            if (u>=0 && v>=0 && u+v<=1) return true;
        }
        return false;
    }
    static void cannon(ServerLevel level,ServerPlayer player,Vec3 start,Vec3 end) {
        org.academy.internal.common.ability.meltdowner.beam.MeltdownerBeamActions.damageAlong(level,player,
                org.academy.internal.common.ability.Skills.PARTICLE_WAVE_CANNON.get(),start,end,1.2f,40,.01f,1,1,false);
    }
    private static void finish(String outcome) {
        try { Files.writeString(directory.resolve("erosion-result.txt"),outcome); }
        catch (java.io.IOException failure) { throw new IllegalStateException(failure); }
        done = true;
    }
}
