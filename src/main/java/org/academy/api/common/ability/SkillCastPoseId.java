package org.academy.api.common.ability;

/** Presentation clips. Declaration order is part of the network protocol. */
public enum SkillCastPoseId {
    NONE("none", false, false, false, 0.0f),
    MENTAL_REMOTE_CLICK("mental_remote_click", false, false, false, 0.25f),
    MENTAL_TEMPLE_FOCUS("mental_temple_focus", true, false, false, 0.0f),
    VECTOR_PALM_SNAP("vector_palm_snap", false, true, false, 0.55f),
    VECTOR_GROUND_STOMP("vector_ground_stomp", false, true, true, 0.90f),
    VECTOR_CHARGE_BRACE("vector_charge_brace", true, true, true, 0.15f),
    DARKMATTER_MATTER_WEAVE("darkmatter_matter_weave", true, false, true, 0.0f),
    DARKMATTER_SLASH_SWEEP("darkmatter_slash_sweep", false, true, false, 0.65f),
    ELECTRO_COIN_CHARGE("electro_coin_charge", true, true, true, 0.20f),
    ELECTRO_RAILGUN_FIRE("electro_railgun_fire", false, true, false, 1.00f),
    ELECTRO_ARC_SNAP("electro_arc_snap", false, false, false, 0.40f),
    ELECTRO_SPEAR_THRUST("electro_spear_thrust", false, true, false, 0.60f),
    ELECTRO_NOVA_BURST("electro_nova_burst", false, true, true, 0.75f),
    ELECTRO_SKY_CALL("electro_sky_call", false, true, false, 0.70f),
    ELECTRO_MAGNET_CHANNEL("electro_magnet_channel", true, false, true, 0.0f),
    ELECTRO_BIO_OVERDRIVE("electro_bio_overdrive", false, true, true, 0.45f),
    TELEPORT_FINGER_LOCK("teleport_finger_lock", true, false, false, 0.0f),
    TELEPORT_SNAP_BLINK("teleport_snap_blink", false, true, false, 0.45f),
    TELEPORT_DART_FLICK("teleport_dart_flick", false, false, false, 0.35f),
    TELEPORT_SPATIAL_SLICE("teleport_spatial_slice", false, true, false, 0.55f),
    TELEPORT_COOP_LINK("teleport_coop_link", false, false, true, 0.25f),
    MELT_PALM_BEAM("melt_palm_beam", false, true, false, 0.80f),
    MELT_CANNON_CHARGE("melt_cannon_charge", true, true, true, 0.35f),
    MELT_SHIELD_WALL("melt_shield_wall", true, true, true, 0.0f),
    MELT_JET_DASH("melt_jet_dash", false, true, true, 0.65f),
    MELT_ZERO_POINT_CUT("melt_zero_point_cut", false, true, false, 0.90f),
    VECTOR_ABYSS_SEVER("vector_abyss_sever", false, true, false, 0.75f),
    VECTOR_WING_SURGE("vector_wing_surge", false, true, true, 0.70f),
    AERO_BREEZE_FLICK("aero_breeze_flick", false, false, false, 0.30f),
    AERO_PALM_PUSH("aero_palm_push", false, true, true, 0.65f),
    AERO_VORTEX_WEAVE("aero_vortex_weave", true, false, true, 0.15f),
    AERO_DOME_HOLD("aero_dome_hold", false, false, true, 0.25f),
    MENTAL_QUEEN_SHATTER("mental_queen_shatter", false, true, false, 0.70f),
    DARKMATTER_WINGS_SPREAD("darkmatter_wings_spread", false, true, true, 0.0f);

    private static final SkillCastPoseId[] VALUES = values();

    private final String clipName;
    private final boolean defaultLooping;
    private final boolean fullBody;
    private final boolean dualFirstPersonArm;
    private final float cameraImpulseStrength;

    SkillCastPoseId(String clipName, boolean defaultLooping, boolean fullBody,
                    boolean dualFirstPersonArm, float cameraImpulseStrength) {
        this.clipName = clipName;
        this.defaultLooping = defaultLooping;
        this.fullBody = fullBody;
        this.dualFirstPersonArm = dualFirstPersonArm;
        this.cameraImpulseStrength = cameraImpulseStrength;
    }

    /** @return the animation clip name */
    public String clipName() {
        return clipName;
    }

    /** @return whether the clip loops by default */
    public boolean defaultLooping() {
        return defaultLooping;
    }

    /** @return whether the clip animates the full body */
    public boolean fullBody() {
        return fullBody;
    }

    /** @return whether the clip animates both arms in first person */
    public boolean dualFirstPersonArm() {
        return dualFirstPersonArm;
    }

    /** @return the normalized camera impulse strength */
    public float cameraImpulseStrength() {
        return cameraImpulseStrength;
    }

    /**
     * @param ordinal the wire ordinal
     * @return the pose at that ordinal, or {@link #NONE} if out of range
     */
    public static SkillCastPoseId fromOrdinal(int ordinal) {
        return ordinal >= 0 && ordinal < VALUES.length ? VALUES[ordinal] : NONE;
    }
}
