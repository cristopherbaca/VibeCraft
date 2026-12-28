package dev.vibecraft.item;

import com.mojang.serialization.Codec;
import dev.vibecraft.mod.VibeCraft;
import io.netty.buffer.ByteBuf;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Switchable abilities of VibeCraft equipment. The choice is stored on the item itself, and only the server changes it. */
public final class Abilities {
    static final DeferredRegister<DataComponentType<?>> COMPONENTS = DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, VibeCraft.MOD_ID);
    private static final DeferredHolder<DataComponentType<?>, DataComponentType<Map<String, String>>> MODES = COMPONENTS.register("modes", () -> DataComponentType.<Map<String, String>>builder()
            .persistent(Codec.unboundedMap(Codec.STRING, Codec.STRING)).networkSynchronized(ByteBufCodecs.map(HashMap::new, ByteBufCodecs.STRING_UTF8, ByteBufCodecs.STRING_UTF8, 32)).build());

    /** The first value is the default. */
    public record Ability(String id, List<String> values) {
        static Ability of(String id, String... values) { return new Ability(id, List.of(values)); }
        /** On unless switched off. */
        static Ability on(String id) { return of(id, "on", "off"); }
        static Ability off(String id) { return of(id, "off", "on"); }
        public Component title() { return Component.translatable("ability.vibecraft." + id); }
        public Component title(String value) { return Component.translatableWithFallback("ability.vibecraft.value." + value, value); }
    }

    /** An item with abilities. The first one is what the mode key switches. */
    public interface Holder { List<Ability> abilities(); }

    private Abilities() {}

    public static List<Ability> of(ItemStack stack) { return stack.getItem() instanceof Holder h ? h.abilities() : List.of(); }

    private static Ability find(ItemStack stack, String id) { return of(stack).stream().filter(a -> a.id.equals(id)).findFirst().orElse(null); }

    /** The chosen value, or the default. Never a value the item does not know, whatever its data says. */
    public static String get(ItemStack stack, String id) {
        Ability a = find(stack, id);
        if (a == null) return "";
        Map<String, String> m = stack.get(MODES.get());
        String v = m == null ? null : m.get(id);
        return v != null && a.values.contains(v) ? v : a.values.getFirst();
    }

    public static boolean on(ItemStack stack, String id) { return get(stack, id).equals("on"); }

    public static String next(ItemStack stack, String id) {
        Ability a = find(stack, id);
        return a == null ? "" : a.values.get((a.values.indexOf(get(stack, id)) + 1) % a.values.size());
    }

    /** Server only. @return false when the item has no such ability or value */
    public static boolean set(ServerPlayer p, ItemStack stack, String id, String value) {
        Ability a = find(stack, id);
        if (a == null || !a.values.contains(value)) return false;
        Map<String, String> m = new HashMap<>(stack.getOrDefault(MODES.get(), Map.of()));
        m.put(id, value);
        stack.set(MODES.get(), Map.copyOf(m));
        if (id.equals("drops")) {
            enchant(p, stack, Enchantments.FORTUNE, value.equals("fortune") ? 5 : 0);
            enchant(p, stack, Enchantments.SILK_TOUCH, value.equals("silk_touch") ? 1 : 0);
        }
        p.displayClientMessage(a.title().copy().append(": ").append(a.title(value)).withStyle(ChatFormatting.AQUA), true);
        return true;
    }

    private static void enchant(ServerPlayer p, ItemStack stack, net.minecraft.resources.ResourceKey<Enchantment> key, int level) {
        var e = p.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key);
        net.minecraft.world.item.enchantment.EnchantmentHelper.updateEnchantments(stack, m -> m.set(e, level));
    }

    /** Client to server: the player changes an ability of an item they carry. An empty value means the next one, an empty ability the item's main one. */
    public record Change(int slot, String ability, String value) implements CustomPacketPayload {
        public static final Type<Change> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(VibeCraft.MOD_ID, "ability"));
        public static final StreamCodec<ByteBuf, Change> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Change::slot, ByteBufCodecs.stringUtf8(40), Change::ability, ByteBufCodecs.stringUtf8(40), Change::value, Change::new);
        @Override public Type<Change> type() { return TYPE; }
    }

    public static void change(Player player, Change c) {
        if (!(player instanceof ServerPlayer p) || c.slot < 0 || c.slot >= p.getInventory().getContainerSize()) return;
        ItemStack stack = p.getInventory().getItem(c.slot);
        List<Ability> all = of(stack);
        if (all.isEmpty()) return;
        if (!p.hasPermissions(GearPolicy.get().abilityPermission) && !p.server.isSingleplayerOwner(p.getGameProfile())) {
            p.displayClientMessage(Component.translatable("message.vibecraft.not_allowed"), true);
            return;
        }
        String id = c.ability.isEmpty() ? all.getFirst().id : c.ability;
        if (set(p, stack, id, c.value.isEmpty() ? next(stack, id) : c.value)) p.inventoryMenu.broadcastChanges();
    }

    /** Lines for the tooltip: what is switched to something else than its default. */
    static void describe(ItemStack stack, List<Component> lines) {
        for (Ability a : of(stack)) {
            String v = get(stack, a.id);
            if (!v.equals(a.values.getFirst())) lines.add(a.title().copy().append(": ").append(a.title(v)).withStyle(ChatFormatting.DARK_AQUA));
        }
    }
}
