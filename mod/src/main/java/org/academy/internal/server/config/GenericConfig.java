package org.academy.internal.server.config;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.TypeAdapter;
import com.google.gson.annotations.SerializedName;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import org.academy.api.common.gson.TypeHandler;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class GenericConfig {
    public static final String KEY = "generic";
    private static volatile boolean hackAllDamageVitalSuppressionEnabled;

    public static boolean isHackAllDamageVitalSuppressionEnabled() {
        return hackAllDamageVitalSuppressionEnabled;
    }

    public static void setHackAllDamageVitalSuppressionEnabled(boolean enabled) {
        hackAllDamageVitalSuppressionEnabled = enabled;
    }

    @SerializedName("general")
    public final GeneralSettings general = new GeneralSettings();

    @SerializedName("worldgen")
    public final WorldgenSettings worldgen = new WorldgenSettings();

    @SerializedName("friendlyFire")
    public final FriendlyFireSettings friendlyFire = new FriendlyFireSettings();

    @SerializedName("structureRestoration")
    public final StructureRestorationSettings structureRestoration = new StructureRestorationSettings();

    public static class StructureRestorationSettings {
        public boolean enabled = true;
        public boolean allowOfflineOwners = true;
        public int restTicks = 100;
        public int checkIntervalTicks = 20;
        public int candidatesPerTick = 4;
        public int retryTicks = 100;
    }

    public static class GeneralSettings {

        @SerializedName("blockDestruction")
        public boolean blockDestruction = true;

        @SerializedName("pvp")
        public boolean pvp = true;

        @SerializedName("devMode")
        public boolean devMode = false;

        @SerializedName("hackAllDamageVitalSuppression")
        public boolean hackAllDamageVitalSuppression = false;

        @SerializedName("reflectionTagPrefixes")
        public final List<String> reflectionTagPrefixes = new ArrayList<>(List.of("*"));
    }

    public static class WorldgenSettings {

        @SerializedName("generateImagPhaseLakes")
        public boolean generateImagPhaseLakes = true;
    }

    public static class FriendlyFireSettings {

        @SerializedName("ctaWhitelist")
        public final List<String> ctaWhitelist = new ArrayList<>();
    }

    void migrateLegacyKeys(JsonObject root) {
        var booleanMap = objectAt(root, "booleanMap");
        if (booleanMap != null) {
            if (booleanMap.has("destroyBlocks") && missingGeneralKey(root, "blockDestruction")) {
                general.blockDestruction = booleanMap.get("destroyBlocks").getAsBoolean();
            }
            if (booleanMap.has("attackPlayer") && missingGeneralKey(root, "pvp")) {
                general.pvp = booleanMap.get("attackPlayer").getAsBoolean();
            }
            if (booleanMap.has("devMode") && missingGeneralKey(root, "devMode")) {
                general.devMode = booleanMap.get("devMode").getAsBoolean();
            }
            if (booleanMap.has("genPhaseLiquid") && !worldgenHas(root)) {
                worldgen.generateImagPhaseLakes = booleanMap.get("genPhaseLiquid").getAsBoolean();
            }
        }
        var stringListMap = objectAt(root, "stringListMap");
        if (stringListMap != null && !friendlyFireHas(root)
                && stringListMap.has("ctaFriendlyFireWhitelist")
                && stringListMap.get("ctaFriendlyFireWhitelist").isJsonArray()) {
            friendlyFire.ctaWhitelist.clear();
            for (var element : stringListMap.getAsJsonArray("ctaFriendlyFireWhitelist")) {
                friendlyFire.ctaWhitelist.add(element.getAsString());
            }
        }
    }

    private static boolean missingGeneralKey(JsonObject root, String key) {
        return !sectionHas(root, "general", key);
    }

    private static boolean worldgenHas(JsonObject root) {
        return sectionHas(root, "worldgen", "generateImagPhaseLakes");
    }

    private static boolean friendlyFireHas(JsonObject root) {
        return sectionHas(root, "friendlyFire", "ctaWhitelist");
    }

    private static boolean sectionHas(JsonObject root, String section, String key) {
        var object = objectAt(root, section);
        return object != null && object.has(key);
    }

    private static @Nullable JsonObject objectAt(JsonObject root, String name) {
        return root.has(name) && root.get(name).isJsonObject() ? root.getAsJsonObject(name) : null;
    }

    public static final class Action implements TypeHandler<GenericConfig> {
        public static final TypeHandler<GenericConfig> INSTANCE = new Action();

        private Action() {
        }

        @Override
        public GenericConfig getDefault() {
            var defaultConfig = new GenericConfig();
            defaultConfig.friendlyFire.ctaWhitelist.add("tamed");
            defaultConfig.friendlyFire.ctaWhitelist.add("touhou_little_maid:maid");
            return defaultConfig;
        }

        @Override
        public TypeAdapter<GenericConfig> getAdapter(Gson gson) {
            var delegate = gson.getAdapter(GenericConfig.class);
            return new TypeAdapter<>() {
                @Override
                public void write(JsonWriter out, GenericConfig value)
                        throws IOException {
                    delegate.write(out, value);
                }

                @Override
                public GenericConfig read(JsonReader in)
                        throws IOException {
                    var element = JsonParser.parseReader(in);
                    var config = delegate.fromJsonTree(element);
                    if (config != null && element.isJsonObject()) {
                        config.migrateLegacyKeys(element.getAsJsonObject());
                    }
                    return config;
                }
            };
        }

        @Override
        public Class<GenericConfig> getTypeClass() {
            return GenericConfig.class;
        }
    }

    @SerializedName("misakaCpPerMsk")
    public float misakaCpPerMsk = 2.0f;

    @SerializedName("misakaRelayLaserDrainPerTick")
    public int misakaRelayLaserDrainPerTick = 2000;

    @SerializedName("misakaRelayHyperDrainMultiplier")
    public int misakaRelayHyperDrainMultiplier = 2;

    public int misakaRelayEnergyTransferPerTick = 4000;

    public int misakaRelayEnergyHyperMultiplier = 4;

    public int misakaEquipmentChargePerTick = 1000;

    @SerializedName("misakaRelayCrashTicks")
    public int misakaRelayCrashTicks = 6000;

    @SerializedName("misakaRelayCrashExplosionPower")
    public float misakaRelayCrashExplosionPower = 5.0f;

    @SerializedName("misakaRelayOrbitHeight")
    public int misakaRelayOrbitHeight = 1000;

    @SerializedName("misakaRelayLaunchTicks")
    public int misakaRelayLaunchTicks = 1200;

    @SerializedName("misakaActiveNetworkCooldownTicks")
    public int misakaActiveNetworkCooldownTicks = 0;

    @SerializedName("misakaOrbitalStrikeMskCost")
    public float misakaOrbitalStrikeMskCost = 200.0f;

    @SerializedName("misakaOrbitalStrikeChargeRateMskPerSec")
    public float misakaOrbitalStrikeChargeRateMskPerSec = 200.0f;

    @SerializedName("misakaOrbitalStrikeChargeNeedMsk")
    public float misakaOrbitalStrikeChargeNeedMsk = 1000.0f;

}
