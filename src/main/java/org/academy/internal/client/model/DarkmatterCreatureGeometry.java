package org.academy.internal.client.model;

import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;

final class DarkmatterCreatureGeometry {
    private DarkmatterCreatureGeometry() {
    }

    static LayerDefinition createBodyLayer() {
        return createBodyLayer(true);
    }

    static LayerDefinition createBodyLayer(boolean detailed) {
        var mesh = new MeshDefinition();
        var all = mesh.getRoot().addOrReplaceChild("all", CubeListBuilder.create(), PartPose.offset(0, 24, 0));
        for (int i = 0; i < 3; i++) addHead(all, i, detailed);
        for (int i = 0; i < 3; i++) addTorso(all, i, detailed);
        for (int i = 0; i < 3; i++) addLimbs(all, i, detailed);
        addAccessories(all, detailed);
        return LayerDefinition.create(mesh, 128, 128);
    }

    private static void addHead(PartDefinition all, int model, boolean detailed) {
        var shell = CubeListBuilder.create()
                .texOffs(0, 0).addBox(-2.6f, -2.3f, -3.5f, 5.2f, 3.8f, 4.6f);
        if (detailed) {
            shell
                    .texOffs(0, 32).addBox(-2.1f, -3.0f, -2.8f, 4.2f, 1.2f, 3.6f)
                    .texOffs(64, 0).addBox(-2.3f, -1.2f, 0.4f, 4.6f, 2.7f, 1.7f)
                    .texOffs(64, 32).addBox(-2.75f, -1.4f, -2.9f, 0.3f, 0.55f, 1.1f)
                    .texOffs(64, 32).addBox(2.45f, -1.4f, -2.9f, 0.3f, 0.55f, 1.1f);
        }
        var head = all.addOrReplaceChild("head_" + model, shell, PartPose.offset(0, -8, -4));
        for (int side : new int[]{-1, 1}) {
            var antenna = CubeListBuilder.create();
            if (detailed) {
                antenna
                        .texOffs(0, 0).addBox(-0.16f, -0.2f, -2.2f, 0.32f, 0.32f, 2.35f)
                        .texOffs(0, 32).addBox(-0.32f, -0.35f, -2.6f, 0.64f, 0.5f, 0.6f);
            }
            head.addOrReplaceChild(side < 0 ? "antenna_left" : "antenna_right", antenna,
                    PartPose.offsetAndRotation(side * 2.15f, -2.4f, -2.8f, 0, side * 0.314159f, side * 0.349066f));
        }
        var horn = CubeListBuilder.create();
        if (model == 0) {
            horn
                    .texOffs(0, 0).addBox(-1.05f, -0.4f, -2.0f, 2.1f, 1.5f, 3.1f)
                    .texOffs(0, 0).addBox(-0.92f, -1.35f, -3.3f, 1.84f, 1.4f, 2.2f)
                    .texOffs(0, 0).addBox(-0.75f, -2.65f, -4.05f, 1.5f, 1.6f, 1.7f)
                    .texOffs(0, 0).addBox(-0.55f, -4.1f, -4.6f, 1.1f, 1.8f, 1.2f)
                    .texOffs(0, 0).addBox(-0.3f, -5.55f, -4.95f, 0.6f, 1.65f, 0.7f);
        } else {
            horn
                    .texOffs(0, 0).addBox(-0.8f, -0.5f, -1.8f, 1.6f, 1.2f, 2.3f)
                    .texOffs(0, 0).addBox(-0.55f, -1.9f, -2.4f, 1.1f, 1.5f, 1.2f)
                    .texOffs(0, 0).addBox(-0.3f, -3.0f, -2.75f, 0.6f, 1.3f, 0.7f);
        }
        head.addOrReplaceChild("horn", horn, PartPose.offset(0, -2, -2.8f));
        if (model == 0) {
            addJaw(head, true, detailed);
            addJaw(head, false, detailed);
        } else {
            var cannon = CubeListBuilder.create();
            if (model == 1) {
                addBarrel(cannon, -0.95f, -0.8f, 0.44f, -0.44f, detailed);
            } else {
                addBarrel(cannon, -2.3f, -2.15f, -0.91f, -1.79f, detailed);
                addBarrel(cannon, 0.4f, 0.55f, 1.79f, 0.91f, detailed);
            }
            head.addOrReplaceChild("cannon", cannon, PartPose.offset(0, -0.65f, -2.6f));
        }
    }

    private static void addJaw(PartDefinition head, boolean left, boolean detailed) {
        var jaw = CubeListBuilder.create()
                .texOffs(0, 0).addBox(-0.58f, -0.35f, -2.1f, 1.16f, 1.35f, 2.4f)
                .texOffs(64, 64).addBox(left ? 0 : -1, -0.2f, -3, 1, 0.85f, 1.7f);
        if (detailed) jaw.texOffs(0, 0).addBox(left ? 0.7f : -1.05f, 0, -3.1f, 0.35f, 0.6f, 0.7f);
        head.addOrReplaceChild(left ? "jaw_left" : "jaw_right", jaw,
                PartPose.offsetAndRotation(left ? -2.15f : 2.15f, 0.75f, -2.7f, 0, left ? 0.20944f : -0.20944f, 0));
    }

    private static void addBarrel(CubeListBuilder cannon, float base, float left, float right, float muzzle,
                                  boolean detailed) {
        cannon.texOffs(0, 0).addBox(base, -0.85f, -2.5f, 1.9f, 1.8f, 2.7f);
        if (!detailed) return;
        cannon.addBox(left, -0.85f, -4.3f, 1.6f, 0.36f, 1.9f)
                .addBox(left, 0.49f, -4.3f, 1.6f, 0.36f, 1.9f)
                .addBox(left, -0.5f, -4.3f, 0.36f, 1, 1.9f)
                .addBox(right, -0.5f, -4.3f, 0.36f, 1, 1.9f)
                .texOffs(64, 32).addBox(muzzle, -0.49f, -2.58f, 0.88f, 0.98f, 0.08f);
    }

    private static void addTorso(PartDefinition all, int model, boolean detailed) {
        var body = CubeListBuilder.create()
                .texOffs(0, 0).addBox(-3.35f, -1.9f, -3.6f, 6.7f, 3.9f, model == 2 ? 10 : 8.7f)
                        .texOffs(0, 0).addBox(-2.65f, -1.4f, 4.6f, 5.3f, 3.0f, 1.65f)
                        .texOffs(0, 32).addBox(-3.5f, -2.0f, -3.8f, 7.0f, 3.4f, 1.6f);
        if (detailed) {
            body
                    .texOffs(64, 0).addBox(-2.9f, 1.7f, -1.8f, 5.8f, 0.42f, 1.1f)
                    .texOffs(64, 0).addBox(-2.8f, 1.7f, 0.0f, 5.6f, 0.42f, 1.1f)
                    .texOffs(64, 0).addBox(-2.7f, 1.7f, 1.8f, 5.4f, 0.42f, 1.1f);
        }
        var torso = all.addOrReplaceChild("torso_" + model, body, PartPose.offset(0, -5.2f, 1.1f));
        for (int side : new int[]{-1, 1}) {
            var shell = detailed ? elytra(side < 0) : DarkmatterCreatureLowDetailGeometry.elytra(side < 0);
            torso.addOrReplaceChild(side < 0 ? "elytra_left" : "elytra_right", shell,
                    PartPose.offset(side * 0.4f, -2.4f, -0.9f));
            if (model == 1) addWing(torso, side, detailed);
        }
        if (model == 2) {
            for (int side : new int[]{-1, 1}) {
                var fin = CubeListBuilder.create().texOffs(0, 64)
                        .addBox(side < 0 ? -1.8f : 0, -0.12f, 0, 1.8f, 0.24f, 2.8f);
                if (detailed) fin.addBox(side < 0 ? -3.15f : 1.35f, -0.09f, 1.2f, 1.8f, 0.18f, 2.8f);
                torso.addOrReplaceChild(side < 0 ? "fin_left" : "fin_right", fin,
                        PartPose.offsetAndRotation(side * 2.5f, 0, 3.5f, 0, -side * 0.436332f, 0));
            }
            var tail = CubeListBuilder.create();
            if (detailed) tail.texOffs(0, 0).addBox(-0.55f, -0.4f, -0.2f, 1.1f, 0.8f, 2.2f);
            tail.texOffs(0, 64).addBox(-2.35f, -0.12f, 1.7f, 4.7f, 0.24f, 1.8f);
            torso.addOrReplaceChild("swim_tail", tail, PartPose.offset(0, 0.6f, 5.5f));
        }
    }

    private static CubeListBuilder elytra(boolean left) {
        return CubeListBuilder.create()
                .texOffs(0, 32).addBox(left ? -2.75f : 0, -0.55f, -2.4f, 2.75f, 1.1f, 2.35f)
                .texOffs(0, 0).addBox(left ? -3f : 2.2f, 0.12f, -2.2f, 0.8f, 0.5f, 2.05f)
                .texOffs(0, 32).addBox(left ? -3.35f : 0, -1, -0.6f, 3.35f, 1.1f, 2.35f)
                .texOffs(0, 0).addBox(left ? -3.6f : 2.8f, 0.12f, -0.4f, 0.8f, 0.5f, 2.05f)
                .texOffs(0, 32).addBox(left ? -3.35f : 0, -1, 1.2f, 3.35f, 1.1f, 2.35f)
                .texOffs(0, 0).addBox(left ? -3.6f : 2.8f, 0.12f, 1.4f, 0.8f, 0.5f, 2.05f)
                .texOffs(0, 32).addBox(left ? -2.35f : 0, -0.55f, 3, 2.35f, 1.1f, 2.35f)
                .texOffs(0, 0).addBox(left ? -2.6f : 1.8f, 0.12f, 3.2f, 0.8f, 0.5f, 2.05f);
    }

    private static void addWing(PartDefinition torso, int side, boolean detailed) {
        var wing = torso.addOrReplaceChild(side < 0 ? "wing_left" : "wing_right", CubeListBuilder.create(),
                PartPose.offset(side * 2.6f, -1.7f, -0.5f));
        float[] offsets = {-1.3f, -0.15f, 1, 2.15f, 3.3f};
        float[] angles = {0.20944f, 0.261799f, 0.314159f, 0.366519f, 0.418879f};
        float[] widths = {5.7f, 6.5f, 7.3f, 6.5f, 5.7f};
        for (int i = 0; i < widths.length; i++) {
            var blade = CubeListBuilder.create();
            float x = side < 0 ? -widths[i] : 0;
            if (detailed || i % 2 == 0) blade.texOffs(0, 64).addBox(x, -0.09f, -0.2f, widths[i], 0.18f, 1.6f);
            if (detailed) blade.texOffs(0, 32).addBox(x, -0.13f, -0.12f, widths[i], 0.08f, 0.12f);
            wing.addOrReplaceChild("wing_blade_" + i, blade,
                    PartPose.offsetAndRotation(0, 0, offsets[i], 0, -side * angles[i], 0));
        }
    }

    private static void addLimbs(PartDefinition all, int model, boolean detailed) {
        var limbs = all.addOrReplaceChild("limbs_" + model, CubeListBuilder.create(), PartPose.ZERO);
        for (int side : new int[]{-1, 1}) {
            addLeg(limbs, side, "front", -2.7f, -side * 0.314159f, model, detailed);
            addLeg(limbs, side, "middle", 0.7f, 0, model, detailed);
            addLeg(limbs, side, "rear", 4.1f, side * 0.314159f, model, detailed);
        }
    }

    private static void addLeg(PartDefinition limbs, int side, String position, float z, float yaw,
                               int model, boolean detailed) {
        boolean front = position.equals("front");
        boolean left = side < 0;
        var thigh = CubeListBuilder.create();
        if (detailed) thigh.texOffs(64, 0).addBox(left ? -2.9f : -0.2f, -0.6f, -0.65f, 3.1f, 1.2f, 1.3f);
        thigh.texOffs(0, 32).addBox(left ? -2.65f : 0.35f, -0.88f, -0.85f, 2.3f, 0.65f, 1.7f);
        if (model == 2 && position.equals("rear")) thigh.addBox(left ? -2.7f : 0.4f, -1.35f, -1.2f, 2.3f, 0.6f, 2.4f);
        var leg = limbs.addOrReplaceChild((left ? "leg_left_" : "leg_right_") + position, thigh,
                PartPose.offsetAndRotation(side * 3.1f, -4.7f, z, 0, yaw, side * 0.261799f));
        var shin = CubeListBuilder.create().texOffs(0, 0).addBox(-0.5f, -0.2f, -0.5f, 1, 3.9f, 1);
        if (detailed) shin.texOffs(0, 32).addBox(-0.65f, -0.3f, -0.7f, 1.3f, 2.6f, 1.4f);
        if (model == 0 && front) shin.texOffs(0, 32).addBox(left ? -0.9f : 0.4f, 0.6f, -0.8f, 0.5f, 2.3f, 1.6f);
        var tibia = leg.addOrReplaceChild("tibia", shin,
                PartPose.offsetAndRotation(side * 2.6f, 0.45f, 0, 0, 0, -side * 0.436332f));
        var foot = CubeListBuilder.create();
        if (detailed) {
            foot
                    .texOffs(64, 64).addBox(-0.6f, -0.25f, -0.95f, 1.2f, 0.65f, 1.8f)
                    .texOffs(0, 0).addBox(-0.5f, 0.06f, -1.55f, 0.34f, 0.35f, 1.0f)
                    .texOffs(0, 0).addBox(0.16f, 0.06f, -1.55f, 0.34f, 0.35f, 1.0f);
        }
        if (model == 1 && front) {
            foot.texOffs(0, 32).addBox(-1.3f, -0.2f, -2.35f, 2.6f, 0.5f, 1.7f);
            if (detailed) {
                foot
                        .texOffs(0, 0).addBox(-1.05f, -0.1f, -2.85f, 0.5f, 0.35f, 0.8f)
                        .texOffs(0, 0).addBox(-0.25f, -0.1f, -2.85f, 0.5f, 0.35f, 0.8f)
                        .texOffs(0, 0).addBox(0.55f, -0.1f, -2.85f, 0.5f, 0.35f, 0.8f);
            }
        }
        tibia.addOrReplaceChild("tarsus", foot,
                PartPose.offsetAndRotation(0, 3.4f, 0, 0, 0, side * 0.174533f));
    }

    private static void addAccessories(PartDefinition all, boolean detailed) {
        all.addOrReplaceChild("additional_0", CubeListBuilder.create(), PartPose.ZERO);
        var armor = all.addOrReplaceChild("additional_1", CubeListBuilder.create(), PartPose.offset(0, -8.7f, 1.1f));
        float[] offsets = {-1.6f, 0.25f, 2.1f, 3.95f};
        for (int side : new int[]{-1, 1}) {
            for (int i = 0; i < offsets.length; i++) {
                var plate = CubeListBuilder.create();
                if (detailed || i % 2 == 0) plate.texOffs(0, 32).addBox(-1.55f, -0.35f, -0.6f, 3.1f, 0.65f, 2.7f);
                if (detailed) plate.texOffs(0, 0).addBox(-1.3f, -0.15f, 1.5f, 2.6f, 0.36f, 1.15f);
                armor.addOrReplaceChild("armor_" + side + "_" + i, plate,
                        PartPose.offsetAndRotation(side * 1.5f, -0.12f, offsets[i], 0, 0, side * 0.20944f));
            }
        }
        var sensors = all.addOrReplaceChild("additional_2", CubeListBuilder.create(), PartPose.offset(0, -8.4f, 0));
        for (int side : new int[]{-1, 1}) {
            var sensor = CubeListBuilder.create()
                    .texOffs(0, 0).addBox(-0.18f, -3.4f, -0.18f, 0.36f, 3.5f, 0.36f);
            if (detailed) {
                sensor
                        .texOffs(0, 32).addBox(-0.75f, -3.65f, -0.36f, 1.5f, 0.4f, 0.72f)
                        .texOffs(0, 64).addBox(-0.48f, -3.7f, -0.38f, 0.96f, 0.13f, 0.76f);
            }
            sensors.addOrReplaceChild(side < 0 ? "sensor_left" : "sensor_right", sensor,
                    PartPose.offsetAndRotation(side * 1.5f, 0, 0, 0.20944f, 0, side * 0.279253f));
        }
        var mount = all.addOrReplaceChild("additional_3", CubeListBuilder.create()
                .texOffs(0, 32).addBox(-1.6f, -0.3f, -1.25f, 3.2f, 1.7f, 2.5f),
                PartPose.offset(0, -9.3f, 3.2f));
        var cannon = detailed ? CubeListBuilder.create()
                .texOffs(0, 0).addBox(-0.9f, -0.8f, -4.1f, 1.8f, 0.35f, 4.1f)
                .texOffs(0, 0).addBox(-0.9f, 0.45f, -4.1f, 1.8f, 0.35f, 4.1f)
                .texOffs(0, 0).addBox(-0.9f, -0.46f, -4.1f, 0.35f, 0.92f, 4.1f)
                .texOffs(0, 0).addBox(0.55f, -0.46f, -4.1f, 0.35f, 0.92f, 4.1f)
                .texOffs(64, 32).addBox(-0.55f, -0.45f, -2.0f, 1.1f, 0.9f, 0.15f)
                : DarkmatterCreatureLowDetailGeometry.dorsalCannon();
        mount.addOrReplaceChild("dorsal_cannon", cannon,
                PartPose.offsetAndRotation(0, -0.55f, -0.45f, -0.139626f, 0, 0));
    }
}
