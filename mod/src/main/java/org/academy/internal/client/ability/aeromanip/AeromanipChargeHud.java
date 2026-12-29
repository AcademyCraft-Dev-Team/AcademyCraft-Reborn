package org.academy.internal.client.ability.aeromanip;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.jspecify.annotations.Nullable;
import org.academy.api.common.ability.Skill;
import org.academy.internal.common.ability.aeromanip.charge.AeromanipChargeTier;
import org.academy.internal.common.ability.aeromanip.charge.AeromanipChargeSync;
import org.academy.internal.common.ability.aeromanip.charge.AeromanipChargeProgress;
import org.academy.internal.common.ability.aeromanip.skills.lv1.AirflowJet;
import org.academy.internal.common.ability.aeromanip.AirMobility;
import org.academy.internal.common.ability.aeromanip.skills.lv3.LaminarCutter;
import org.misaka.MisakaNetworkClient;

import java.util.List;
import java.util.Locale;

@EventBusSubscriber(Dist.CLIENT)
public final class AeromanipChargeHud {
    private static @Nullable Skill activeSkill;
    private static int startTick;
    private static long gesture;
    private static final AeromanipChargeProgress PROGRESS = new AeromanipChargeProgress();
    private static @Nullable Skill lastSkill;
    private static AeromanipChargeSync.@Nullable Quote quote;
    private static boolean jetPropelling;

    private AeromanipChargeHud() {
    }

    public static void begin(@Nullable Skill skill) {
        var player = Minecraft.getInstance().player;
        if (player == null || skill == null) return;
        activeSkill = skill;
        lastSkill = skill;
        quote = null;
        jetPropelling = false;
        PROGRESS.begin(++gesture);
        MisakaNetworkClient.send(new AeromanipChargeSync.Request(skill.getKeyString(), gesture));
        startTick = player.tickCount;
        show(player.tickCount);
    }

    public static void end(Skill skill) {
        if (activeSkill != skill) return;
        clear();
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post ignored) {
        var player = Minecraft.getInstance().player;
        if (player != null) AirMobility.applySupport(player);
        if (activeSkill == null) return;
        if (player == null || !player.isAlive() || player.isRemoved()) {
            clear();
            return;
        }
        show(player.tickCount);
    }

    private static void show(int currentTick) {
        var player = Minecraft.getInstance().player;
        if (player == null || activeSkill == null || activeSkill instanceof LaminarCutter) return;
        var tier = PROGRESS.tier();
        var label = Component.translatable(jetPropelling
                ? "hud.academy.aeromanip_charge.propelling" : tierTranslationKey(tier));
        player.displayClientMessage(Component.translatable(
                "hud.academy.aeromanip_charge",
                activeSkill.getTranslatedName(),
                PROGRESS.awaitingConfirmation(Math.max(0, currentTick - startTick), activeSkill instanceof LaminarCutter)
                        ? Component.translatable("hud.academy.aeromanip_charge.confirming", label) : label
        ), true);
    }

    public static void confirm(long serverGesture, int tier, boolean released, AeromanipChargeSync.@Nullable Quote update) {
        if (!PROGRESS.matches(serverGesture)) return;
        if (tier == -1) {
            clear();
            var player = Minecraft.getInstance().player;
            if (player != null) player.sendSystemMessage(Component.translatable("message.academy.aeromanip.charge_cancelled"));
            return;
        }
        if (!PROGRESS.accept(serverGesture, tier)) return;
        if (update != null) quote = update;
        if (released && lastSkill instanceof AirflowJet && tier == AeromanipChargeTier.FULL.ordinal()) {
            jetPropelling = activeSkill == lastSkill;
        }
    }

    public static List<String> laminarStatus() {
        if (!(activeSkill instanceof LaminarCutter)) return List.of();
        if (quote == null) return List.of(Component.translatable("hud.academy.laminar_status.waiting").getString());
        var cast = quote.castTier() < 0
                ? Component.translatable("hud.academy.laminar_status.unavailable")
                : Component.translatable(tierTranslationKey(AeromanipChargeTier.values()[quote.castTier()]));
        var stage = Component.translatable("hud.academy.laminar_status.release", cast).getString();
        var air = Component.translatable("hud.academy.laminar_status.air",
                format(quote.ownAir()), format(quote.reserveAir())).getString();
        if (quote.nextCp() < 0) return List.of(stage, air);
        return List.of(stage, air, Component.translatable("hud.academy.laminar_status.next_cost",
                format(quote.nextCp()), format(quote.nextAir())).getString());
    }

    private static String format(float amount) {
        return String.format(Locale.ROOT, "%.1f", amount);
    }

    private static String tierTranslationKey(AeromanipChargeTier tier) {
        return switch (tier) {
            case INSTANT -> "hud.academy.aeromanip_charge.instant";
            case HALF -> "hud.academy.aeromanip_charge.half";
            case FULL -> "hud.academy.aeromanip_charge.full";
        };
    }

    private static void clear() {
        var player = Minecraft.getInstance().player;
        var usedActionBar = activeSkill != null && !(activeSkill instanceof LaminarCutter);
        activeSkill = null;
        quote = null;
        jetPropelling = false;
        if (player != null && usedActionBar) player.displayClientMessage(Component.empty(), true);
    }
}
