package org.academy.addon;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.BooleanArgument;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.FloatArgument;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.academy.addon.common.darkmatter.Darkmatter;
import org.academy.addon.common.darkmatter.skills.lv5.DarkmatterSixWings;
import org.academy.addon.registry.AddonAbilityCategories;
import org.academy.api.common.registries.Registries;

import java.util.Locale;

import static org.academy.AcademyServices.ABILITIES;

final class DarkmatterDebugCommands {
    static LiteralArgumentBuilder<CommandSourceStack> register() {
        return Commands.literal("darkmatter")
                .then(Commands.literal("info")
                        .executes(ctx -> {
                            sendInfo(ctx, ctx.getSource().getPlayerOrException());
                            return Command.SINGLE_SUCCESS;
                        })
                        .then(Commands.argument("target", EntityArgument.player())
                                .executes(ctx -> {
                                    sendInfo(ctx, EntityArgument.getPlayer(ctx, "target"));
                                    return Command.SINGLE_SUCCESS;
                                })))
                .then(Commands.literal("level")
                        .then(Commands.argument("target", EntityArgument.player())
                                .then(Commands.argument("value", ABILITIES.abilityLevelArgument())
                                        .executes(ctx -> {
                                            var player = EntityArgument.getPlayer(ctx, "target");
                                            var value = IntegerArgument.getInteger(ctx, "value");
                                            ABILITIES.system(ctx).setPlayerLevel(player.getUUID(), value);
                                            Darkmatter.resourceService().requestSync(player);
                                            sendInfo(ctx, player);
                                            return Command.SINGLE_SUCCESS;
                                        }))))
                .then(Commands.literal("phase")
                        .then(Commands.argument("target", EntityArgument.player())
                                .then(Commands.argument("alpha_points", IntegerArgument.integer(0, 250))
                                        .executes(ctx -> phase(ctx, EntityArgument.getPlayer(ctx, "target"),
                                                IntegerArgument.getInteger(ctx, "alpha_points"))))))
                .then(Commands.literal("mp")
                        .then(Commands.argument("target", EntityArgument.player())
                                .then(Commands.argument("natural", FloatArgument.floatArg(0))
                                        .then(Commands.argument("created", FloatArgument.floatArg(0))
                                                .then(Commands.argument("cp_debt", FloatArgument.floatArg(0))
                                                        .then(Commands.argument("reserved", FloatArgument.floatArg(0))
                                                                .executes(ctx -> pools(ctx,
                                                                        EntityArgument.getPlayer(ctx, "target"),
                                                                        FloatArgument.getFloat(ctx, "natural"),
                                                                        FloatArgument.getFloat(ctx, "created"),
                                                                        FloatArgument.getFloat(ctx, "cp_debt"),
                                                                        FloatArgument.getFloat(ctx, "reserved")))))))))
                .then(Commands.literal("gamma")
                        .then(Commands.argument("target", EntityArgument.player())
                                .then(Commands.argument("active", BooleanArgument.bool())
                                        .executes(ctx -> gamma(ctx, EntityArgument.getPlayer(ctx, "target"),
                                                BooleanArgument.getBool(ctx, "active"))))))
                .then(Commands.literal("proficiency")
                        .then(Commands.argument("target", EntityArgument.player())
                                .then(Commands.argument("skill", IdentifierArgument.id())
                                        .suggests(SuggestionProviders.serverOnly((_, ctx, builder) ->
                                                ABILITIES.suggestLearnedSkills(ctx.getSource().entity(), builder)))
                                        .then(Commands.argument("value", FloatArgument.floatArg(0, 3000))
                                                .executes(DarkmatterDebugCommands::proficiency)))));
    }

    private static void sendInfo(CommandContext<CommandSourceStack> ctx, ServerPlayer player) {
        var manager = Darkmatter.resourceService();
        var phase = manager.getPhaseSnapshot(player);
        var mp = manager.getView(player);
        var message = Component.literal(String.format(Locale.ROOT,
                "§e[Darkmatter: %s]§r\nL%d points=%d α=%d(%.2f/%.0f%%) β=%d(%.2f/%.0f%%) γ=%d(%.2f/%.0f%%) active=%s\nMP natural=%.2f created=%.2f total=%.2f / effective=%.2f base=%.2f\nCP debt=%.2f reserved-limit=%.2f",
                player.getName().getString(), phase.abilityLevel(), phase.totalPoints(),
                phase.alphaPoints(), phase.alphaPower(), phase.alphaRatio() * 100,
                phase.betaPoints(), phase.betaPower(), phase.betaRatio() * 100,
                phase.gammaPoints(), phase.gammaPower(), phase.gammaRatio() * 100,
                phase.gammaActive(), mp.naturalMatter(), mp.createdMatter(), mp.totalMatter(),
                mp.effectiveCapacity(), mp.baseCapacity(), mp.createdCpDebt(), mp.reservedMatter()));
        ctx.getSource().sendSuccess(() -> message, false);
    }

    private static int phase(CommandContext<CommandSourceStack> ctx, ServerPlayer player, int points) {
        if (!Darkmatter.resourceService().setAlphaPoints(player, points)) {
            ctx.getSource().sendFailure(Component.literal("Unable to set darkmatter phase points."));
            return 0;
        }
        sendInfo(ctx, player);
        return Command.SINGLE_SUCCESS;
    }

    private static int pools(CommandContext<CommandSourceStack> ctx, ServerPlayer player,
                             float natural, float created, float debt, float reserved) {
        if (!Darkmatter.resourceService()
                .debugSetPools(player, natural, created, debt, reserved)) {
            ctx.getSource().sendFailure(Component.literal(
                    "Unable to apply pools; check category, learned generation, CP and base capacity."));
            return 0;
        }
        sendInfo(ctx, player);
        return Command.SINGLE_SUCCESS;
    }

    private static int gamma(CommandContext<CommandSourceStack> ctx, ServerPlayer player,
                             boolean active) {
        if (!DarkmatterSixWings.Server.debugSetActive(player, active)) {
            ctx.getSource().sendFailure(Component.literal("Unable to set γ state."));
            return 0;
        }
        sendInfo(ctx, player);
        return Command.SINGLE_SUCCESS;
    }

    private static int proficiency(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        var player = EntityArgument.getPlayer(ctx, "target");
        var id = IdentifierArgument.getId(ctx, "skill");
        var value = FloatArgument.getFloat(ctx, "value");
        var skill = Registries.SKILLS.get(id).map(Holder.Reference::value).orElse(null);
        if (skill == null || skill.getCategory() != AddonAbilityCategories.DARKMATTER.get()
                || !ABILITIES.system(ctx).setPlayerSkillProficiency(player.getUUID(), skill, value)) {
            ctx.getSource().sendFailure(Component.literal("Unable to set darkmatter proficiency for " + id));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal("Set " + id + " proficiency to " + value), false);
        return Command.SINGLE_SUCCESS;
    }
}
