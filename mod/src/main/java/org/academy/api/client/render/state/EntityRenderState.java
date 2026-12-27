package org.academy.api.client.render.state;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.storage.loot.parameters.LootContextParam;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.Map;

public class EntityRenderState {
    private final Map<LootContextParam<?>, Object> data = new IdentityHashMap<>();
    public @Nullable Entity entity;
    public @Nullable EntityType<?> entityType;
    public int id;
    public double x;
    public double y;
    public double z;
    public float xRot;
    public float yRot;
    public float eyeHeight;
    public float boundingBoxWidth;
    public float boundingBoxHeight;
    public float ageInTicks;
    public float partialTick;
    public int lightCoords;
    public int outlineColor;
    public boolean isInvisible;
    public boolean isDiscrete;
    public boolean displayFireAnimation;
    public boolean isInWater;
    public boolean onGround;
    public Pose pose = Pose.STANDING;
    public @Nullable Component nameTag;
    public @Nullable Vec3 nameTagAttachment;

    public void extract(Entity entity, float tick) {
        this.entity = entity;
        id = entity.getId();
        entityType = entity.getType();
        x = Mth.lerp(tick, entity.xOld, entity.getX());
        y = Mth.lerp(tick, entity.yOld, entity.getY());
        z = Mth.lerp(tick, entity.zOld, entity.getZ());
        xRot = Mth.rotLerp(tick, entity.xRotO, entity.getXRot());
        yRot = Mth.rotLerp(tick, entity.yRotO, entity.getYRot());
        eyeHeight = entity.getEyeHeight();
        boundingBoxWidth = entity.getBbWidth();
        boundingBoxHeight = entity.getBbHeight();
        ageInTicks = entity.tickCount + tick;
        partialTick = tick;
        isInvisible = entity.isInvisible();
        isDiscrete = entity.isDiscrete();
        isInWater = entity.isInWater();
        displayFireAnimation = entity.displayFireAnimation();
        onGround = entity.onGround();
        pose = entity.getPose();
        outlineColor = Minecraft.getInstance().shouldEntityAppearGlowing(entity) ? entity.getTeamColor() | 0xff000000 : 0;
        nameTag = entity.getCustomName();
        nameTagAttachment = new Vec3(0, boundingBoxHeight + 0.5, 0);
    }

    public <T> void setRenderData(LootContextParam<T> key, @Nullable T value) {
        if (value == null) data.remove(key);
        else data.put(key, value);
    }

    @SuppressWarnings("unchecked")
    public <T> @Nullable T getRenderData(LootContextParam<T> key) {
        return (T) data.get(key);
    }

    public <T> T getRenderDataOrDefault(LootContextParam<T> key, T fallback) {
        T value = getRenderData(key);
        return value == null ? fallback : value;
    }

    public boolean appearsGlowing() {
        return outlineColor != 0;
    }
}
