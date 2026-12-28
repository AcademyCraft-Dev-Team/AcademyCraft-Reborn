package org.academy.api.server.ability;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.AbilityCategory;
import org.academy.api.common.ability.AbilityResourceItem;
import org.academy.api.common.ability.SyncTypes;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.mentalout.control.MentalControlRuntime;
import org.academy.internal.common.ability.mentalout.control.PlayerControlSessionManager;
import org.jspecify.annotations.Nullable;
import top.theillusivec4.curios.api.CuriosApi;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/** Shared portable-resource routing for players, living actors and Precision Operation callers. */
public final class PortableAbilityResources {
    public static final String CURIO_SLOT = "charm";
    private static final String OCCUPATION_PREFIX = "item_charge/";

    private PortableAbilityResources() {
    }

    public static AbilityResourceItem.@Nullable Type resourceType(AbilityCategory category) {
        if (category == AbilityCategories.AEROMANIP.get()) return AbilityResourceItem.Type.COMPRESSED_AIR;
        if (category == AbilityCategories.ELECTROMASTER.get()) return AbilityResourceItem.Type.IRON_SAND;
        return null;
    }

    /** Backpack index order, offhand, then functional charm slots. One physical stack is counted once. */
    public static List<ItemStack> reservoirs(LivingEntity subject, AbilityResourceItem.Type type) {
        var result = new ArrayList<ItemStack>();
        var seen = Collections.newSetFromMap(new IdentityHashMap<ItemStack, Boolean>());
        if (subject instanceof Player player) {
            for (int index = 0; index < 36; index++) add(result, seen, player.getInventory().getItem(index), type);
        } else add(result, seen, subject.getMainHandItem(), type);
        add(result, seen, subject.getOffhandItem(), type);
        if (ModList.get().isLoaded("curios")) {
            CuriosApi.getCuriosInventory(subject).flatMap(handler -> handler.getStacksHandler(CURIO_SLOT))
                    .ifPresent(handler -> {
                        var stacks = handler.getStacks();
                        for (int index = 0; index < stacks.getSlots(); index++) add(result, seen, stacks.getStackInSlot(index), type);
                    });
        }
        return List.copyOf(result);
    }

    private static void add(List<ItemStack> result, Set<ItemStack> seen, ItemStack stack,
                            AbilityResourceItem.Type type) {
        if (!stack.isEmpty() && stack.getItem() instanceof AbilityResourceItem item
                && item.resourceType() == type && seen.add(stack)) result.add(stack);
    }

    public static AbilityResourceAccount account(LivingEntity subject, AbilityResourceItem.Type type,
                                                  AbilityResourceAccount intrinsic, Runnable changed) {
        return new OrderedResourceAccount(() -> {
            var accounts = new ArrayList<AbilityResourceAccount>();
            accounts.add(intrinsic);
            for (var stack : reservoirs(subject, type)) accounts.add(itemAccount(stack, changed));
            return accounts;
        }, intrinsic);
    }

    private static AbilityResourceAccount itemAccount(ItemStack stack, Runnable changed) {
        var item = (AbilityResourceItem) stack.getItem();
        return new AbilityResourceAccount() {
            @Override public double current() { return item.getResourceStored(stack); }
            @Override public double capacity() { return item.getResourceCapacity(stack); }
            @Override public boolean tryConsume(double amount) {
                if (!Double.isFinite(amount) || amount < 0 || current() + 1.0e-4 < amount) return false;
                if (amount > 0) {
                    float extracted = item.extractResource(stack, (float) amount, false);
                    if (Math.abs(extracted - amount) > 1.0e-4) {
                        item.receiveResource(stack, extracted, false);
                        return false;
                    }
                    changed.run();
                }
                return true;
            }
            @Override public double recover(double amount) {
                if (!Double.isFinite(amount) || amount <= 0) return 0;
                float received = item.receiveResource(stack, (float) Math.min(Float.MAX_VALUE, amount), false);
                if (received > 0) changed.run();
                return received;
            }
        };
    }

    public static boolean canFill(ServerPlayer player, ItemStack stack) {
        return player.isAlive() && !player.isSpectator()
                && !PlayerControlSessionManager.blocksUntrustedWorldAction(player)
                && !MentalControlRuntime.isFrozen(player)
                && stack.getItem() instanceof AbilityResourceItem item
                && item.resourceType() == resourceType(AbilitySystemServer.getSystem(player)
                .getPlayerAbilityCategory(player.getUUID()));
    }

    /** Converts final CP units into stored MP. Capacity and affordability are checked before payment. */
    public static float fill(ServerPlayer player, ItemStack stack, float limit) {
        if (!player.level().getServer().isSameThread()) throw new IllegalStateException("Resource filling requires the server thread");
        if (!Float.isFinite(limit) || limit <= 0 || !canFill(player, stack)) return 0;
        var item = (AbilityResourceItem) stack.getItem();
        var system = AbilitySystemServer.getSystem(player);
        float amount = Math.min(limit, item.getResourceCapacity(stack) - item.getResourceStored(stack));
        amount = Math.min(amount, Math.max(0, system.getPlayerAvailableCP(player.getUUID())));
        if (amount <= 0) return 0;
        var payment = system.itemCpAccount(player, stack.getItem(), 1).debit(amount);
        if (payment == null) return 0;
        float inserted = item.receiveResource(stack, amount, false);
        if (Math.abs(inserted - amount) > 1.0e-4) {
            item.extractResource(stack, inserted, false);
            payment.rollback();
            return 0;
        }
        payment.commit();
        player.getInventory().setChanged();
        system.schedulePlayerSync(player.getUUID(), SyncTypes.CP_DATA);
        return inserted;
    }

    public static String occupationId(Item item) {
        var id = BuiltInRegistries.ITEM.getKey(item);
        return AcademyCraft.academy(OCCUPATION_PREFIX + id.getNamespace() + "/" + id.getPath()).toString();
    }

    public static boolean isItemOccupation(Identifier id) {
        if (!id.getNamespace().equals(AcademyCraft.MOD_ID) || !id.getPath().startsWith(OCCUPATION_PREFIX)) return false;
        String[] parts = id.getPath().substring(OCCUPATION_PREFIX.length()).split("/", 2);
        if (parts.length != 2) return false;
        var itemId = Identifier.tryParse(parts[0] + ":" + parts[1]);
        return itemId != null && BuiltInRegistries.ITEM.getValue(itemId) instanceof AbilityResourceItem;
    }
}
