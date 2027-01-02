package org.academy.addon.common.mentalout.control;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import org.academy.AcademyCraft;
import org.academy.api.common.data.SavedDataType;
import org.academy.api.common.entitycontrol.BlockWorkRegion;
import org.academy.api.common.entitycontrol.WorkSettings;
import org.jspecify.annotations.Nullable;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class WorkOrderData extends SavedData {
    public static final Codec<WorkOrderData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Entry.CODEC.listOf().fieldOf("orders").forGetter(WorkOrderData::entries),
            Codec.INT.optionalFieldOf("version", 1).forGetter(unused -> 2)
    ).apply(instance, (entries, version) -> {
        if (version < 1 || version > 2)
            throw new IllegalArgumentException("Unsupported work order version: " + version);
        return new WorkOrderData(entries);
    }));
    public static final SavedDataType<WorkOrderData> TYPE = new SavedDataType<>(
            AcademyCraft.academy("mental_work_orders"), WorkOrderData::new, CODEC);

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        return TYPE.save(this, tag, registries);
    }
    private final LinkedHashMap<String, Entry> orders = new LinkedHashMap<>();
    private final Map<String, Map<UUID, LinkedHashSet<String>>> byController = new HashMap<>();
    private final Map<String, Set<String>> byOrder = new HashMap<>();
    public WorkOrderData() {
    }

    private WorkOrderData(List<Entry> entries) {
        entries.forEach(this::put);
    }

    public static WorkOrderData get(MinecraftServer server) {
        return TYPE.get(server.overworld().getDataStorage());
    }

    private static boolean same(Entry first, Entry second) {
        if (!first.orderId.equals(second.orderId) || first.revision != second.revision
                || first.paused != second.paused || first.returning != second.returning || first.faulted != second.faulted
                || first.priority != second.priority || !first.settings.equals(second.settings)
                || !first.region().equals(second.region()) || first.cargo.size() != second.cargo.size()) return false;
        for (int i = 0; i < first.cargo.size(); i++) {
            var a = first.cargo.get(i);
            var b = second.cargo.get(i);
            if (a.getCount() != b.getCount() || !ItemStack.isSameItemSameComponents(a, b)) return false;
        }
        return true;
    }

    public List<Entry> entries() {
        return List.copyOf(orders.values());
    }

    public int size() {
        return orders.size();
    }

    public List<Entry> order(UUID controller, UUID orderId) {
        var owner = controller.toString();
        return byOrder.getOrDefault(orderId.toString(), Set.of()).stream().map(orders::get)
                .filter(entry -> entry.controller().equals(owner)).toList();
    }

    public List<Entry> selected(UUID controller, Collection<UUID> subjects) {
        var indexed = byController.get(controller.toString());
        if (indexed == null) return List.of();
        var result = new ArrayList<Entry>();
        for (var subject : subjects)
            for (var key : indexed.getOrDefault(subject, new LinkedHashSet<>())) {
                var entry = orders.get(key);
                if (entry != null) result.add(entry);
            }
        return List.copyOf(result);
    }

    public List<Entry> recoveryBatch(int maximum) {
        var result = new ArrayList<Entry>();
        for (int i = Math.min(maximum, orders.size()); i > 0; i--) {
            var next = orders.pollFirstEntry();
            result.add(next.getValue());
            orders.put(next.getKey(), next.getValue());
        }
        return result;
    }

    public void put(Entry entry) {
        var old = orders.get(entry.key());
        if (old != null && same(old, entry)) return;
        if (old != null && !old.orderId().equals(entry.orderId())) removeOrderIndex(old);
        orders.put(entry.key(), entry);
        byOrder.computeIfAbsent(entry.orderId(), ignored -> new HashSet<>()).add(entry.key());
        byController.computeIfAbsent(entry.controller(), ignored -> new HashMap<>())
                .computeIfAbsent(UUID.fromString(entry.subject()), ignored -> new LinkedHashSet<>()).add(entry.key());
        setDirty();
    }

    public void remove(String key) {
        var old = orders.remove(key);
        if (old == null) return;
        removeOrderIndex(old);
        var indexed = byController.get(old.controller());
        var subject = UUID.fromString(old.subject());
        var keys = indexed.get(subject);
        keys.remove(key);
        if (keys.isEmpty()) indexed.remove(subject);
        if (indexed.isEmpty()) byController.remove(old.controller());
        setDirty();
    }

    private void removeOrderIndex(Entry old) {
        var keys = byOrder.get(old.orderId());
        keys.remove(old.key());
        if (keys.isEmpty()) byOrder.remove(old.orderId());
    }

    public record Entry(String controller, String subject, ResourceLocation source, ResourceLocation dimension,
                        BlockPos minimum, BlockPos maximum, WorkSettings settings, int priority,
                        boolean paused, List<ItemStack> cargo, String orderId, long revision, boolean returning,
                        boolean faulted) {
        public static final Codec<Entry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("controller").forGetter(Entry::controller),
                Codec.STRING.fieldOf("subject").forGetter(Entry::subject),
                ResourceLocation.CODEC.fieldOf("source").forGetter(Entry::source),
                ResourceLocation.CODEC.fieldOf("dimension").forGetter(Entry::dimension),
                BlockPos.CODEC.fieldOf("minimum").forGetter(Entry::minimum),
                BlockPos.CODEC.fieldOf("maximum").forGetter(Entry::maximum),
                WorkSettings.CODEC.fieldOf("settings").forGetter(Entry::settings),
                Codec.INT.fieldOf("priority").forGetter(Entry::priority),
                Codec.BOOL.fieldOf("paused").forGetter(Entry::paused),
                ItemStack.CODEC.listOf().fieldOf("cargo").forGetter(Entry::cargo),
                Codec.STRING.optionalFieldOf("order_id", "").forGetter(Entry::orderId),
                Codec.LONG.optionalFieldOf("revision", 0L).forGetter(Entry::revision),
                Codec.BOOL.optionalFieldOf("returning", false).forGetter(Entry::returning),
                Codec.BOOL.optionalFieldOf("faulted", false).forGetter(Entry::faulted)
        ).apply(instance, Entry::new));

        public Entry {
            controller = UUID.fromString(controller).toString();
            subject = UUID.fromString(subject).toString();
            Objects.requireNonNull(source);
            Objects.requireNonNull(settings);
            new BlockWorkRegion(dimension, minimum, maximum, !settings.positions().isEmpty());
            cargo = copyNonEmpty(cargo);
            if (orderId.isEmpty()) orderId = UUID.nameUUIDFromBytes((controller + "/" + source + "/"
                    + dimension + "/" + minimum + "/" + maximum + "/" + settings + "/" + priority)
                    .getBytes(StandardCharsets.UTF_8)).toString();
            orderId = UUID.fromString(orderId).toString();
            if (revision < 0) throw new IllegalArgumentException("Negative order revision");
        }

        public Entry(String controller, String subject, ResourceLocation source, ResourceLocation dimension,
                     BlockPos minimum, BlockPos maximum, WorkSettings settings, int priority,
                     boolean paused, List<ItemStack> cargo) {
            this(controller, subject, source, dimension, minimum, maximum, settings, priority, paused, cargo, "", 0, false, false);
        }

        private static List<ItemStack> copyNonEmpty(List<@Nullable ItemStack> stacks) {
            return stacks.stream().filter(stack -> stack != null && !stack.isEmpty())
                    .map(ItemStack::copy).toList();
        }

        @Override
        public List<ItemStack> cargo() {
            return copyNonEmpty(cargo);
        }

        public BlockWorkRegion region() {
            return new BlockWorkRegion(dimension, minimum, maximum, !settings.positions().isEmpty());
        }

        public String key() {
            return controller + "/" + source + "/" + subject + (returning ? "/return/" + orderId : "");
        }

        public Entry withPaused(boolean value) {
            return new Entry(controller, subject, source, dimension, minimum, maximum, settings,
                    priority, value, cargo, orderId, revision + 1, returning, value && faulted);
        }

        public Entry withCargo(List<ItemStack> value) {
            boolean unchanged = value.size() == cargo.size();
            for (int i = 0; unchanged && i < value.size(); i++) {
                var a = value.get(i);
                var b = cargo.get(i);
                unchanged = a.getCount() == b.getCount() && ItemStack.isSameItemSameComponents(a, b);
            }
            if (unchanged) return this;
            return new Entry(controller, subject, source, dimension, minimum, maximum, settings,
                    priority, paused, value, orderId, revision + 1, returning, faulted);
        }

        public Entry asReturning() {
            return new Entry(controller, subject, source, dimension, minimum, maximum, settings,
                    priority, true, cargo, orderId, revision + 1, true, false);
        }

        public Entry withFault() {
            return new Entry(controller, subject, source, dimension, minimum, maximum, settings,
                    priority, true, cargo, orderId, revision + 1, returning, true);
        }
    }
}
