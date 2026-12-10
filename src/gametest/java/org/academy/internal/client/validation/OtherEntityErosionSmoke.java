package org.academy.internal.client.validation;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.ThrownItemRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.zombie.Husk;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import org.academy.AcademyCraft;
import org.academy.internal.client.render.entitycut.VanillaEntitySnapshot;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.erosion.ErosionFragment;
import org.academy.internal.common.erosion.LivingErosion;
import org.academy.internal.common.world.item.Items;

import java.util.List;
import java.util.Set;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID, value = Dist.CLIENT)
public final class OtherEntityErosionSmoke {
    private static final boolean ENABLED = "smoke".equals(System.getenv("ACADEMY_BEAM_EROSION_TEST"));
    private static volatile int[] ids;
    private static volatile int[] fragmentIds;
    private static double[] releaseHeights;
    private static volatile List<Vec3> axes;
    private static volatile int stage;
    private static volatile String error;
    private static BlockPos base;
    private static int frames;
    private OtherEntityErosionSmoke() {}

    @SubscribeEvent public static void renderers(EntityRenderersEvent.RegisterRenderers event) {
        if (ENABLED) event.registerEntityRenderer(EntityTypes.HUSK, ObjRenderer::new);
    }

    @SubscribeEvent public static void setupProfile(net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent event) {
        if (ENABLED) event.enqueueWork(() -> org.academy.api.common.geometry.EntityMaterialProfiles.register(
                EntityTypes.HUSK,org.academy.api.common.geometry.MaterialGrid.box(0,5,0,16,14,16)));
    }

    /** Test-only living entity rendered entirely by NeoForge's real Wavefront item model. */
    private static final class ObjRenderer extends EntityRenderer<Husk, ThrownItemRenderState> {
        private final ItemModelResolver models;
        ObjRenderer(EntityRendererProvider.Context context) { super(context); models = context.getItemModelResolver(); }
        @Override public ThrownItemRenderState createRenderState() { return new ThrownItemRenderState(); }
        @Override public void extractRenderState(Husk entity, ThrownItemRenderState state, float partial) {
            super.extractRenderState(entity,state,partial);
            models.updateForNonLiving(state.item,Items.MAGNETIC_HOOK.get().getDefaultInstance(), ItemDisplayContext.NONE,entity);
        }
        @Override public void submit(ThrownItemRenderState state, PoseStack pose, SubmitNodeCollector out, CameraRenderState camera) {
            pose.pushPose();
            pose.translate(-.483,.95,-.491);
            state.item.submit(pose,out,state.lightCoords,OverlayTexture.NO_OVERLAY,0);
            pose.popPose();
        }
    }

    static void setup(ServerLevel level, BlockPos wall) {
        base = wall.offset(4,3,0);
        var types = List.of(EntityTypes.CREEPER, org.academy.internal.common.world.entity.EntityTypes.MISAKA_SISTER.get(), EntityTypes.HUSK);
        var created = new int[types.size()];
        for (int i=0;i<types.size();i++) {
            var mob = (Mob)types.get(i).create(level, EntitySpawnReason.COMMAND);
            mob.setPos(Vec3.atBottomCenterOf(base.east(i*2)));
            mob.setNoAi(true);
            mob.setNoGravity(true);
            mob.setPersistenceRequired();
            mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(250);
            mob.setHealth(250);
            mob.setYRot(180); mob.setYHeadRot(180); mob.yBodyRot = 180;
            level.addFreshEntity(mob);
            created[i] = mob.getId();
        }
        ids = created;
    }

    @SubscribeEvent public static void client(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (!ENABLED || ids == null || mc.level == null || error != null) return;
        try {
            if (stage == 0 && axes == null) {
                var points = new java.util.ArrayList<Vec3>();
                for (int id : ids) {
                    if (!(mc.level.getEntity(id) instanceof LivingEntity entity)) return;
                    var raw = new VanillaEntitySnapshot().capture(entity,1,false);
                    if (raw.isEmpty()) return;
                    Vec3 point = null;
                    for (double y = .58; y >= .32 && point == null; y -= .025)
                        for (double x : new double[]{0,.04,-.04,.09,-.09,.15,-.15})
                            if (BeamErosionSmoke.covers(raw.get(),x,y*entity.getBbHeight())) {
                                point = new Vec3(x,y*entity.getBbHeight(),0);
                                break;
                            }
                    if (point == null) throw new IllegalStateException("no occupied test ray for "+entity.getType()
                            +" bounds "+raw.get().mesh().triangles().stream().flatMap(t -> t.vertices().stream())
                            .map(v -> new AABB(v.position(),v.position())).reduce(AABB::minmax));
                    points.add(point);
                }
                axes = List.copyOf(points);
            } else if (stage == 1 && ++frames >= 12) {
                for (int i=0; i<ids.length; i++) {
                    var entity = (LivingEntity)mc.level.getEntity(ids[i]);
                    if (!entity.hasData(AttachmentTypes.LIVING_EROSION)) return;
                    var raw = new VanillaEntitySnapshot().capture(entity,1,false).orElseThrow();
                    var cut = new VanillaEntitySnapshot().capture(entity,1).orElseThrow();
                    checkTemperature(cut, false, entity.getType().toString());
                    var ray = axes.get(i);
                    boolean hole = false, rim = false;
                    for (int dx=-8; dx<=8; dx++) for (int dy=-8; dy<=8; dy++) {
                        double x = ray.x+dx*.04, y = ray.y+dy*.04;
                        if (!BeamErosionSmoke.covers(raw,x,y)) continue;
                        boolean visible = BeamErosionSmoke.covers(cut,x,y);
                        hole |= dx*dx+dy*dy < 20 && !visible;
                        rim |= dx*dx+dy*dy > 35 && visible;
                    }
                    if (!hole || !rim) {
                        Screenshot.grab(mc.gameDirectory,"entity-erosion-diagnostic.png",mc.gameRenderer.mainRenderTarget(),1, _ -> {});
                        throw new IllegalStateException("posed surface for "+entity.getType()
                                +" hole="+hole+" rim="+rim+" raw="+raw.mesh().triangles().size()+" cut="+cut.mesh().triangles().size()
                                +" box="+raw.mesh().triangles().stream().flatMap(t -> t.vertices().stream())
                                .map(v -> new AABB(v.position(),v.position())).reduce(AABB::minmax)+" position="+entity.position()
                                +" hp="+entity.getHealth()+" alive="+entity.isAlive()+" probe="+ray);
                    }
                }
                stage = 2;
                Screenshot.grab(mc.gameDirectory,"entity-erosion.png",mc.gameRenderer.mainRenderTarget(),1, ignored -> stage = 3);
            } else if (stage == 4) {
                for (int id : fragmentIds) {
                    if (!(mc.level.getEntity(id) instanceof ErosionFragment fragment) || fragment.pieces().isEmpty()) return;
                    var snap = new VanillaEntitySnapshot().capture(fragment,1,false);
                    if (snap.isEmpty() || snap.get().mesh().isEmpty() || snap.get().materials().isEmpty())
                        throw new IllegalStateException("missing skinned client fragment "+fragment.pieces().getFirst().source());
                    checkTemperature(snap.get(), false, "fragment " + fragment.pieces().getFirst().source());
                }
                stage = 5;
            }
        } catch (Throwable failure) { error = failure.toString(); }
    }

    static void verifyCold(Minecraft mc) {
        var capture = new VanillaEntitySnapshot();
        for (int id : ids) checkTemperature(capture.capture((LivingEntity)mc.level.getEntity(id),1).orElseThrow(), true, "body " + id);
        for (int id : fragmentIds) checkTemperature(capture.capture(mc.level.getEntity(id),1,false).orElseThrow(), true, "fragment " + id);
    }

    static void heal(ServerLevel level, boolean full) {
        for (int id : ids) {
            var actor = (LivingEntity)level.getEntity(id);
            if (!actor.hasData(AttachmentTypes.LIVING_EROSION)) throw new IllegalStateException("premature healing " + id);
            float target = actor.getMaxHealth() - (full ? 0 : 1);
            actor.heal(Math.max(0, target - actor.getHealth()));
            if (actor.getHealth() != target) throw new IllegalStateException("healing " + actor.getType()
                    + " reached " + actor.getHealth() + ", expected " + target);
        }
    }

    static void restored(ServerLevel level, Arrow arrow) {
        for (int i = 0; i < ids.length; i++) {
            var actor = (LivingEntity)level.getEntity(ids[i]);
            var from = actor.position().add(axes.get(i)).add(0,0,-2);
            if (actor.hasData(AttachmentTypes.LIVING_EROSION) || ProjectileUtil.getEntityHitResult(level,arrow,from,
                    from.add(0,0,4),actor.getBoundingBox().inflate(.2), e -> e == actor,0) == null)
                throw new IllegalStateException("healed projectile collision " + actor.getType());
            if (!(level.getEntity(fragmentIds[i]) instanceof ErosionFragment)) throw new IllegalStateException("lost detached piece");
        }
    }

    static boolean restored(Minecraft mc) {
        var capture = new VanillaEntitySnapshot();
        for (int i = 0; i < ids.length; i++) {
            var actor = (LivingEntity)mc.level.getEntity(ids[i]);
            if (actor.hasData(AttachmentTypes.LIVING_EROSION)) return false;
            var expected = capture.capture(actor,1,false).orElseThrow();
            var actual = capture.capture(actor,1).orElseThrow();
            if (!actual.mesh().triangles().equals(expected.mesh().triangles()))
                throw new IllegalStateException("healed model " + actor.getType());
            checkTemperature(capture.capture(mc.level.getEntity(fragmentIds[i]),1,false).orElseThrow(), true, "detached healed body");
        }
        return true;
    }

    private static void checkTemperature(org.academy.api.client.render.entitycut.EntityVisualSnapshot snap, boolean cold, String label) {
        var colors = snap.mesh().triangles().stream().flatMap(t -> t.vertices().stream()).map(v -> v.color()).distinct().toList();
        boolean orange = colors.stream().anyMatch(c -> (c >>> 16 & 255) >= 200 && (c >>> 8 & 255) < 200 && (c & 255) < 110);
        if (orange == cold || cold && !colors.contains(0xff302a29) && !colors.contains(0xff463935))
            throw new IllegalStateException(label + " cold=" + cold + " tints=" + colors);
    }

    static boolean verify(ServerLevel level, ServerPlayer player, Arrow arrow) {
        if (error != null) throw new IllegalStateException(error);
        if (axes == null) return false;
        if (stage == 0) {
            player.teleportTo(level,base.getX()+2.5,base.getY()-.4,base.getZ()-5.5,Set.of(),0,0,true);
            for (int i=0; i<ids.length; i++) {
                var actor = (LivingEntity)level.getEntity(ids[i]);
                var center = actor.position().add(axes.get(i));
                var a = center.add(0,0,-2); var b = center.add(0,0,2);
                org.academy.internal.common.ability.meltdowner.beam.MeltdownerBeamActions.damageAlong(level,player,
                        org.academy.internal.common.ability.Skills.PARTICLE_WAVE_CANNON.get(),a,b,1.2f,1,0,1,1,false);
                if (!actor.hasData(AttachmentTypes.LIVING_EROSION)) throw new IllegalStateException("missing cannon wound "+actor.getType());
                if (ProjectileUtil.getEntityHitResult(level,arrow,a,b,actor.getBoundingBox().inflate(.2), e -> e == actor,0) != null)
                    throw new IllegalStateException("blocked projectile bore "+actor.getType());
            }
            stage = 1;
        }
        if (stage == 5) {
            for (int i=0; i<fragmentIds.length; i++) {
                var fragment = level.getEntity(fragmentIds[i]);
                if (fragment == null || fragment.getY() >= releaseHeights[i]-.05) return false;
            }
            return true;
        }
        if (stage != 3) return false;
        fragmentIds = new int[ids.length];
        releaseHeights = new double[ids.length];
        for (int i=0; i<ids.length; i++) {
            int id = ids[i];
            var actor = (LivingEntity)level.getEntity(id);
            for (double x = -.5; x <= .5; x += .12) {
                double height = actor.getType() == EntityTypes.HUSK ? .54 : .36;
                var a = actor.position().add(x,actor.getBbHeight()*height,-1);
                LivingErosion.hit(level,actor,a,a.add(0,0,2),.1f);
            }
            var fragments = level.getEntitiesOfClass(ErosionFragment.class,actor.getBoundingBox().inflate(2));
            var fragment = fragments.stream().filter(f -> f.pieces().stream().anyMatch(p ->
                    p.source().isPresent() && p.source().get().entity().equals(actor.getUUID()))).findFirst().orElseThrow();
            fragmentIds[i] = fragment.getId();
            releaseHeights[i] = fragment.getY();
        }
        stage = 4;
        return false;
    }
}
