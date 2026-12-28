package dev.vibecraft.item;

import dev.vibecraft.mod.VibeCraft;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Infinite Storage. The item only holds a number; the contents are saved with the world. So they survive if the item burns
 * or is lost, a copied item opens the same backpack, and nothing can be duplicated.
 */
public final class Backpack extends Item {
    public static final int PAGES = 8, SLOTS = 54;
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, VibeCraft.MOD_ID);
    private static final DeferredHolder<DataComponentType<?>, DataComponentType<UUID>> ID = Abilities.COMPONENTS.register("backpack", () -> DataComponentType.<UUID>builder().persistent(UUIDUtil.CODEC).networkSynchronized(UUIDUtil.STREAM_CODEC).build());
    public static final DeferredHolder<MenuType<?>, MenuType<Menu>> MENU = MENUS.register("backpack", () -> new MenuType<>((id, inv) -> new Menu(id, inv, new SimpleContainer(SLOTS), null), FeatureFlags.VANILLA_SET));
    public static final DeferredItem<Backpack> BACKPACK = VibeGear.ITEMS.register("vibe_backpack", Backpack::new);

    Backpack() { super(new Item.Properties().stacksTo(1).rarity(net.minecraft.world.item.Rarity.EPIC).fireResistant()); }

    static void register(IEventBus modBus) { MENUS.register(modBus); }

    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer p) open(p, p.getItemInHand(hand));
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
    }

    static void openCarried(ServerPlayer p) {
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) if (p.getInventory().getItem(i).is(BACKPACK)) { open(p, p.getInventory().getItem(i)); return; }
        ToolJobs.say(p, Component.translatable("message.vibecraft.no_backpack"));
    }

    public static void open(ServerPlayer p, ItemStack stack) {
        if (!stack.has(ID.get())) stack.set(ID.get(), UUID.randomUUID());
        UUID id = stack.get(ID.get());
        p.openMenu(new SimpleMenuProvider((window, inv, x) -> new Menu(window, inv, Vaults.of(p.server).get(id), id), stack.getHoverName()));
    }

    /** @return what did not fit */
    public static ItemStack insert(MinecraftServer server, ItemStack backpack, ItemStack items) {
        if (!backpack.has(ID.get())) backpack.set(ID.get(), UUID.randomUUID());
        return Vaults.of(server).get(backpack.get(ID.get())).addItem(items);
    }

    @Override public int getEntityLifespan(ItemStack stack, Level level) { return Integer.MAX_VALUE; }
    @Override public void appendHoverText(ItemStack s, TooltipContext c, List<Component> lines, TooltipFlag f) { VibeRanged.lore(lines, s, "backpack", "backpack_use"); }

    /** All backpacks of a world. */
    static final class Vaults extends SavedData {
        private final Map<UUID, SimpleContainer> all = new HashMap<>();

        static Vaults of(MinecraftServer s) { return s.overworld().getDataStorage().computeIfAbsent(new Factory<>(Vaults::new, Vaults::load, null), "vibecraft_backpacks"); }

        SimpleContainer get(UUID id) {
            return all.computeIfAbsent(id, i -> {
                SimpleContainer c = new SimpleContainer(PAGES * SLOTS) { @Override public boolean canPlaceItem(int slot, ItemStack s) { return allowed(s); } };
                c.addListener(x -> setDirty());
                return c;
            });
        }

        private static Vaults load(CompoundTag tag, HolderLookup.Provider regs) {
            Vaults v = new Vaults();
            for (Tag t : tag.getList("backpacks", Tag.TAG_COMPOUND)) {
                CompoundTag b = (CompoundTag) t;
                SimpleContainer c = v.get(b.getUUID("id"));
                for (Tag i : b.getList("items", Tag.TAG_COMPOUND)) {
                    int slot = ((CompoundTag) i).getInt("at");
                    if (slot >= 0 && slot < c.getContainerSize()) ItemStack.parse(regs, ((CompoundTag) i).get("item")).ifPresent(s -> c.getItems().set(slot, s));
                }
            }
            return v;
        }

        @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider regs) {
            ListTag list = new ListTag();
            all.forEach((id, c) -> {
                ListTag items = new ListTag();
                for (int i = 0; i < c.getContainerSize(); i++) if (!c.getItem(i).isEmpty()) {
                    CompoundTag e = new CompoundTag();
                    e.putInt("at", i);
                    e.put("item", c.getItem(i).save(regs));
                    items.add(e);
                }
                if (items.isEmpty()) return;
                CompoundTag b = new CompoundTag();
                b.putUUID("id", id);
                b.put("items", items);
                list.add(b);
            });
            tag.put("backpacks", list);
            return tag;
        }
    }

    private static boolean allowed(ItemStack s) { return !s.is(BACKPACK); }

    /** Six rows of the current page over the player's inventory. */
    public static final class Menu extends AbstractContainerMenu {
        private final Container vault;
        private final UUID id;
        private final DataSlot page = DataSlot.standalone();

        Menu(int window, Inventory inv, Container vault, UUID id) {
            super(MENU.get(), window);
            this.vault = vault;
            this.id = id;
            addDataSlot(page);
            for (int i = 0; i < SLOTS; i++) addSlot(new PageSlot(vault, i, 8 + i % 9 * 18, 18 + i / 9 * 18));
            for (int i = 0; i < 27; i++) addSlot(new Slot(inv, i + 9, 8 + i % 9 * 18, 140 + i / 9 * 18));
            for (int i = 0; i < 9; i++) addSlot(new Slot(inv, i, 8 + i * 18, 198));
        }

        public int page() { return page.get(); }

        /** On the server a window onto the current page; the client only knows the slots it is shown. */
        private final class PageSlot extends Slot {
            private final int at;
            PageSlot(Container c, int at, int x, int y) { super(c, at, x, y); this.at = at; }
            private int index() { return id == null ? at : page.get() * SLOTS + at; }
            @Override public ItemStack getItem() { return container.getItem(index()); }
            @Override public void set(ItemStack s) { container.setItem(index(), s); setChanged(); }
            @Override public ItemStack remove(int n) { return container.removeItem(index(), n); }
            @Override public int getContainerSlot() { return index(); }
            @Override public boolean mayPlace(ItemStack s) { return allowed(s); }
        }

        @Override public boolean clickMenuButton(Player p, int button) {
            if (button < 0 || button >= PAGES) return false;
            page.set(button);
            broadcastChanges();
            return true;
        }

        @Override public ItemStack quickMoveStack(Player p, int index) {
            Slot slot = slots.get(index);
            if (!slot.hasItem()) return ItemStack.EMPTY;
            ItemStack stack = slot.getItem(), before = stack.copy();
            if (index < SLOTS) { if (!moveItemStackTo(stack, SLOTS, slots.size(), true)) return ItemStack.EMPTY; }
            else if (!allowed(stack) || !moveItemStackTo(stack, 0, SLOTS, false)) return ItemStack.EMPTY;
            if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY); else slot.setChanged();
            return before;
        }

        /** Open only while the player still carries this backpack. */
        @Override public boolean stillValid(Player p) { return id == null || p.getInventory().hasAnyMatching(s -> s.is(BACKPACK) && id.equals(s.get(ID.get()))); }
    }
}
