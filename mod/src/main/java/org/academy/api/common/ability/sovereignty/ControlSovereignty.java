package org.academy.api.common.ability.sovereignty;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.academy.AcademyCraft;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

@EventBusSubscriber
public final class ControlSovereignty {
    private static final AtomicLong NEXT_WARNING = new AtomicLong();
    private static volatile SovereigntyPolicy policy = new SovereigntyPolicy();

    private ControlSovereignty() {
    }

    public static void configure(SovereigntyPolicy settings) {
        policy = settings;
    }

    public static boolean trusted(String owner) {
        return policy.trusted(owner);
    }

    public static boolean isSovereign(Player player) {
        return has(player, 1);
    }

    public static boolean inputGuard(Player player) {
        return has(player, 2);
    }

    public static boolean actionReplay(Player player) {
        return has(player, 4);
    }

    public static boolean velocityGuard(Player player) {
        return has(player, 8);
    }

    public static boolean serverRecheck(Player player) {
        return has(player, 16);
    }

    private static boolean has(Player player, int bit) {
        try {
            var mask = player.getExistingDataOrNull(Attachments.STATE.get());
            return mask != null && (mask & bit) != 0 && !player.isRemoved() && player.isAlive();
        } catch (RuntimeException | LinkageError failure) {
            warn("state", failure);
            return false;
        }
    }

    public static SovereigntyLease grant(Player player, Identifier source) {
        if (!(player instanceof ServerPlayer serverPlayer) || !canGrant(serverPlayer)) return () -> {
        };
        var lease = player.getData(Attachments.LEASES.get()).grant(source);
        var server = serverPlayer.level().getServer();
        return () -> server.execute(lease::release);
    }

    public static void maintain(ServerPlayer player, Identifier source, boolean active) {
        if (active && canGrant(player)) {
            player.getData(Attachments.LEASES.get()).maintain(source, true);
        } else {
            var book = player.getExistingDataOrNull(Attachments.LEASES.get());
            if (book != null) book.maintain(source, false);
        }
    }

    private static boolean canGrant(ServerPlayer player) {
        return policy.enabled && player.level().getServer().isSameThread() && player.isAlive()
                && !player.isRemoved() && !player.hasDisconnected();
    }

    private static void publish(ServerPlayer player, boolean active) {
        try {
            player.setData(Attachments.STATE.get(), active ? policy.mask() : 0);
            NeoForge.EVENT_BUS.post(new Changed(player, active));
        } catch (RuntimeException | LinkageError failure) {
            warn("synchronization", failure);
        }
    }

    private static void clear(Player player) {
        if (!(player instanceof ServerPlayer)) return;
        var book = player.getExistingDataOrNull(Attachments.LEASES.get());
        if (book != null) book.clear();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void death(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) clear(player);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        clear(event.getEntity());
    }

    @SubscribeEvent
    public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        clear(event.getEntity());
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) clear(player);
    }

    public static void warn(String site, Throwable failure) {
        long now = System.currentTimeMillis();
        long previous = NEXT_WARNING.get();
        if (now >= previous && NEXT_WARNING.compareAndSet(previous, now + 30_000))
            LoggerFactory.getLogger(ControlSovereignty.class).warn("Control sovereignty fallback at {}", site, failure);
    }

    public static final class Attachments {
        public static final DeferredRegister<AttachmentType<?>> REGISTER =
                DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, AcademyCraft.MOD_ID);
        private static final Supplier<AttachmentType<Integer>> STATE = REGISTER.register("control_sovereignty",
                () -> AttachmentType.builder(() -> 0).sync(ByteBufCodecs.VAR_INT).build());
        private static final Supplier<AttachmentType<LeaseBook>> LEASES = REGISTER.register("sovereignty_leases",
                () -> AttachmentType.builder(holder -> new LeaseBook(active -> publish((ServerPlayer) holder, active))).build());

        private Attachments() {
        }
    }

    public static final class Changed extends PlayerEvent {
        private final boolean active;

        private Changed(ServerPlayer player, boolean active) {
            super(player);
            this.active = active;
        }

        public boolean active() {
            return active;
        }
    }
}
