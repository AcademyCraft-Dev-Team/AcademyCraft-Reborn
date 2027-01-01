package org.academy.internal.common.world.item;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.world.level.Level;
import org.academy.AcademyCraft;
import org.academy.api.common.energy.AcademyEnergyItem;
import org.academy.api.common.misaka.MisakaEquipmentSlots;

import java.util.function.Consumer;

public final class MisakaEquipmentItem extends Item implements AcademyEnergyItem {
    public static final int ENERGY_CAPACITY = 120_000;
    private final Kind kind;

    public MisakaEquipmentItem(Properties properties, Kind kind) {
        super(properties.stacksTo(1)
                .component(DataComponents.EQUIPPABLE, Equippable.builder(kind.armorSlot).build())
                .component(ItemDataComponents.ENERGY.get(), 0)
                .component(ItemDataComponents.EQUIPMENT_ENABLED.get(), false));
        this.kind = kind;
    }

    public static boolean enabled(ItemStack stack) {
        return stack.getOrDefault(ItemDataComponents.EQUIPMENT_ENABLED.get(), false);
    }

    public static void setEnabled(ItemStack stack, boolean enabled) {
        if (stack.getItem() instanceof MisakaEquipmentItem) {
            stack.set(ItemDataComponents.EQUIPMENT_ENABLED.get(), enabled);
        }
    }

    public Kind kind() {
        return kind;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (player.isShiftKeyDown()) {
            if (!level.isClientSide()) {
                setEnabled(stack, !enabled(stack));
                player.sendOverlayMessage(Component.translatable("message.academy.equipment.toggled",
                        stack.getHoverName(), Component.translatable(enabled(stack)
                                ? "message.academy.equipment.on" : "message.academy.equipment.off")));
            }
            return InteractionResult.SUCCESS;
        }
        return super.use(level, player, hand);
    }

    @Override
    public int getEnergyStored(ItemStack stack) {
        return Math.clamp(stack.getOrDefault(ItemDataComponents.ENERGY.get(), 0), 0, ENERGY_CAPACITY);
    }

    @Override
    public int getMaxEnergyStored(ItemStack stack) {
        return ENERGY_CAPACITY;
    }

    @Override
    public int receiveEnergy(ItemStack stack, int amount, boolean simulate) {
        if (!stack.is(this)) return 0;
        int received = Math.clamp(amount, 0, ENERGY_CAPACITY - getEnergyStored(stack));
        if (!simulate && received > 0) stack.set(ItemDataComponents.ENERGY.get(), getEnergyStored(stack) + received);
        return received;
    }

    @Override
    public int extractEnergy(ItemStack stack, int amount, boolean simulate) {
        if (!stack.is(this)) return 0;
        int extracted = Math.clamp(amount, 0, getEnergyStored(stack));
        if (!simulate && extracted > 0) stack.set(ItemDataComponents.ENERGY.get(), getEnergyStored(stack) - extracted);
        return extracted;
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return true;
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        return Math.round(13f * getEnergyStored(stack) / ENERGY_CAPACITY);
    }

    @Override
    public int getBarColor(ItemStack stack) {
        return 0x72D9E6;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display,
                                Consumer<Component> tooltip, TooltipFlag flag) {
        tooltip.accept(Component.translatable("tooltip.academy.equipment.energy", getEnergyStored(stack), ENERGY_CAPACITY));
        tooltip.accept(Component.translatable("tooltip.academy.equipment.running",
                Component.translatable(enabled(stack) ? "message.academy.equipment.on" : "message.academy.equipment.off"),
                kind.energyPerTick));
        tooltip.accept(Component.translatable(kind.descriptionId() + ".effect"));
        tooltip.accept(Component.translatable("tooltip.academy.equipment.controls"));
    }

    public enum Kind implements MisakaEquipmentSlots.Kind {
        ELECTRODE("calculation_assist_electrode", EquipmentSlot.HEAD, "necklace", 20, 1_000),
        GOGGLES("electromagnetic_locking_goggles", EquipmentSlot.HEAD, "head", 15, 50),
        BANDAGE("clockwork_bandage", EquipmentSlot.LEGS, "body", 30, 1_000);

        public final Identifier id;
        public final EquipmentSlot armorSlot;
        public final String curioSlot;
        public final int energyPerTick;
        public final float maxMskPerSecond;

        Kind(String name, EquipmentSlot armorSlot, String curioSlot, int energyPerTick, float maxMskPerSecond) {
            id = AcademyCraft.academy(name);
            this.armorSlot = armorSlot;
            this.curioSlot = curioSlot;
            this.energyPerTick = energyPerTick;
            this.maxMskPerSecond = maxMskPerSecond;
        }

        public String descriptionId() {
            return "item.academy." + id.getPath();
        }

        @Override
        public EquipmentSlot armorSlot() {
            return armorSlot;
        }

        @Override
        public String curioSlot() {
            return curioSlot;
        }

        @Override
        public boolean matches(ItemStack stack) {
            return stack.getItem() instanceof MisakaEquipmentItem item && item.kind() == this;
        }
    }
}
