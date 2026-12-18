package org.academy.addon;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.academy.api.common.entitycontrol.GroupControlApi;
import org.academy.api.common.entitycontrol.MentalControlApi;

final class ControlDebugCommands {
    static LiteralArgumentBuilder<CommandSourceStack> register() {
        return Commands.literal("mental_control")
                .then(Commands.argument("target", EntityArgument.entity())
                        .executes(ControlDebugCommands::inspect));
    }

    private static int inspect(CommandContext<CommandSourceStack> context)
            throws CommandSyntaxException {
        var entity = EntityArgument.getEntity(context, "target");
        if (!(entity instanceof LivingEntity living)) {
            context.getSource().sendFailure(Component.literal(
                    "[Mental Control] Target is not a living entity"));
            return 0;
        }
        var snapshot = MentalControlApi.snapshot(living);
        var text = new StringBuilder()
                .append("§e[Mental Control]§r ")
                .append(living.getDisplayName().getString())
                .append(" (").append(living.getUUID()).append(") tick=")
                .append(snapshot.gameTime()).append('\n');
        if (snapshot.controls().isEmpty()) {
            text.append("  no effective control\n");
        } else {
            snapshot.controls().forEach((capability, control) -> text
                    .append("  ").append(capability)
                    .append(" controller=").append(control.controllerId())
                    .append(" source=").append(control.source())
                    .append(" scope=").append(control.scopeId())
                    .append(" priority=").append(control.priority())
                    .append(" expires=").append(control.expiresAt())
                    .append(" directive=").append(control.directive())
                    .append('\n'));
        }
        GroupControlApi.inspect(living).ifPresent(task -> text
                .append("  task=").append(task.command())
                .append(" block=").append(task.currentBlock().orElse(null))
                .append(" pending=").append(task.pendingWork())
                .append(" movement=").append(task.movementState().orElse(null))
                .append(" stalledTicks=").append(task.stalledTicks())
                .append('\n'));
        if (living instanceof Mob mob) {
            var path = mob.getNavigation().getPath();
            text.append("  navigationDone=").append(mob.getNavigation().isDone())
                    .append(" path=").append(path == null ? "none" :
                            "nodes=" + path.getNodeCount() + ", reachable=" + path.canReach());
        }
        context.getSource().sendSuccess(() -> Component.literal(text.toString()), false);
        return snapshot.controls().size();
    }
}
