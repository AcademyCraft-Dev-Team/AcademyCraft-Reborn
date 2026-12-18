package org.academy.addon.registry;

import org.academy.AcademyCraft;
import org.academy.addon.common.darkmatter.DarkmatterStateData;
import org.academy.api.server.ability.PlayerExtensionData;
import org.academy.internal.server.world.level.storage.PlayerData;
import org.academy.internal.server.world.level.storage.WorldData;

public final class DarkmatterStateStore {
    public static final PlayerExtensionData.Key<DarkmatterStateData> KEY = PlayerExtensionData.register(
            AcademyCraft.academy("darkmatter_state"),
            DarkmatterStateData.class,
            DarkmatterStateData::new,
            DarkmatterStateData::repair
    );

    private DarkmatterStateStore() {
    }

    public static void init() {
        PlayerExtensionData.registerSkillAlias("darkmatter_radiation", AddonSkillNames.DARKMATTER_INTERFERENCE);
        PlayerExtensionData.registerSkillAlias("precision_operation", AddonSkillNames.WIDE_AREA_INTERFERENCE);
        PlayerExtensionData.inheritProficiency(AcademyCraft.academy(AddonSkillNames.DARKMATTER_SHAPING),
                AcademyCraft.academy(AddonSkillNames.DARKMATTER_GENERATION));
    }

    public static DarkmatterStateData get(PlayerData data) {
        var legacy = data.getLegacyState("darkmatterState");
        if (legacy != null && !legacy.isJsonNull()) {
            DarkmatterStateData migrated = null;
            try {
                migrated = WorldData.createGson().fromJson(legacy, DarkmatterStateData.class);
            } catch (RuntimeException ignored) {
                migrated = null;
            }
            if (migrated == null) migrated = new DarkmatterStateData();
            migrated.repair();
            data.setExtension(KEY, migrated);
            data.clearLegacyState("darkmatterState");
            return migrated;
        }
        return data.getExtension(KEY);
    }
}
