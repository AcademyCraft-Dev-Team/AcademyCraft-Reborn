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
import org.jspecify.annotations.Nullable;
import top.theillusivec4.curios.api.CuriosApi;

import java.util.*;

public final class PortableAbilityResources {
    public static final String CURIO_SLOT = "charm";
    private static final String OCCUPATION_PREFIX = "item_charge/";
    private static volatile @Nullable Provider provider;

    private PortableAbilityResources() {
    }

    public static AbilityResourceItem.@Nullable Type resourceType(AbilityCategory category) {
        return provider().resourceType(category);
    }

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
                        for (int index = 0; index < stacks.getSlots(); index++)
                            add(result, seen, stacks.getStackInSlot(index), type);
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
            @Override
            public double current() {
                return item.getResourceStored(stack);
            }

            @Override
            public double capacity() {
                return item.getResourceCapacity(stack);
            }

            @Override
            public boolean tryConsume(double amount) {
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

            @Override
            public double recover(double amount) {
                if (!Double.isFinite(amount) || amount <= 0) return 0;
                float received = item.receiveResource(stack, (float) Math.min(Float.MAX_VALUE, amount), false);
                if (received > 0) changed.run();
                return received;
            }
        };
    }

    public static boolean canFill(ServerPlayer player, ItemStack stack) {
        return provider().canFill(player, stack);
    }

    public static float fill(ServerPlayer player, ItemStack stack, float limit) {
        return provider().fill(player, stack, limit);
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

    private static Provider provider() {
        return Objects.requireNonNull(provider, "PortableAbilityResources has not been initialized");
    }

    public static synchronized void install(Provider implementation) {
        if (provider != null) throw new IllegalStateException("PortableAbilityResources already initialized");
        provider = Objects.requireNonNull(implementation);
    }

    public interface Provider {
        AbilityResourceItem.@Nullable Type resourceType(AbilityCategory category);

        boolean canFill(ServerPlayer player, ItemStack stack);

        float fill(ServerPlayer player, ItemStack stack, float limit);
    }
}
