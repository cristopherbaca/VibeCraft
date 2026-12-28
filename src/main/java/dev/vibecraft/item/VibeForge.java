package dev.vibecraft.item;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.vibecraft.mod.VibeCraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.crafting.SizedIngredient;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.Comparator;
import java.util.List;

/** The Vibe Forge: makes equipment from materials in the player's inventory, and strengthens it with Energy Cells. */
public final class VibeForge {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(VibeCraft.MOD_ID);
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, VibeCraft.MOD_ID);
    private static final DeferredRegister<RecipeType<?>> TYPES = DeferredRegister.create(Registries.RECIPE_TYPE, VibeCraft.MOD_ID);
    private static final DeferredRegister<RecipeSerializer<?>> SERIALIZERS = DeferredRegister.create(Registries.RECIPE_SERIALIZER, VibeCraft.MOD_ID);

    public static final DeferredBlock<Station> BLOCK = BLOCKS.register("vibe_forge", () -> new Station(BlockBehaviour.Properties.of().strength(4, 1200).sound(SoundType.NETHERITE_BLOCK).lightLevel(s -> 10).noOcclusion()));
    public static final DeferredItem<BlockItem> ITEM = VibeGear.ITEMS.register("vibe_forge", () -> new BlockItem(BLOCK.get(), new Item.Properties().rarity(Rarity.RARE).fireResistant()));
    public static final DeferredHolder<MenuType<?>, MenuType<Menu>> MENU = MENUS.register("vibe_forge", () -> new MenuType<>((id, inv) -> new Menu(id, inv, ContainerLevelAccess.NULL), FeatureFlags.VANILLA_SET));
    public static final DeferredHolder<RecipeType<?>, RecipeType<Forging>> TYPE = TYPES.register("forging", () -> RecipeType.simple(VibeGear.id("forging")));
    private static final DeferredHolder<RecipeSerializer<?>, RecipeSerializer<Forging>> SERIALIZER = SERIALIZERS.register("forging", Forging.Serializer::new);
    private static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> POWER = Abilities.COMPONENTS.register("power", () -> DataComponentType.<Integer>builder().persistent(Codec.intRange(0, 3)).networkSynchronized(ByteBufCodecs.VAR_INT).build());
    public static final int MOST_POWER = 3, UPGRADE = 1000;

    private VibeForge() {}

    static void register(IEventBus modBus) { BLOCKS.register(modBus); MENUS.register(modBus); TYPES.register(modBus); SERIALIZERS.register(modBus); }

    /** How often an item was strengthened, 0 to 3. */
    public static int power(ItemStack s) { return s.getOrDefault(POWER.get(), 0); }
    static float strength(ItemStack s) { return 1 + 0.5f * power(s); }
    /** Only items whose effect grows with it. */
    public static boolean canStrengthen(ItemStack s) { return s.is(VibeRanged.BOW) || s.is(VibeRanged.CROSSBOW) || s.is(VibeDevices.STAFF) || s.is(VibeDevices.GAUNTLET); }
    public static int cost(ItemStack s) { return 2 * (power(s) + 1); }

    /** A recipe whose ingredients are counted in the inventory instead of laid out. */
    public record Forging(List<SizedIngredient> ingredients, ItemStack result) implements Recipe<CraftingInput> {
        @Override public boolean matches(CraftingInput in, Level level) { return false; }
        @Override public ItemStack assemble(CraftingInput in, HolderLookup.Provider regs) { return result.copy(); }
        @Override public boolean canCraftInDimensions(int w, int h) { return true; }
        @Override public ItemStack getResultItem(HolderLookup.Provider regs) { return result; }
        @Override public boolean isSpecial() { return true; } // keeps it out of the vanilla recipe book
        @Override public RecipeSerializer<?> getSerializer() { return SERIALIZER.get(); }
        @Override public RecipeType<?> getType() { return TYPE.get(); }

        public static int count(Inventory inv, SizedIngredient i) { int n = 0; for (ItemStack s : inv.items) if (i.ingredient().test(s)) n += s.getCount(); return n; }
        public boolean affordable(Inventory inv) { return ingredients.stream().allMatch(i -> count(inv, i) >= i.count()); }

        static final class Serializer implements RecipeSerializer<Forging> {
            private static final MapCodec<Forging> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(SizedIngredient.FLAT_CODEC.listOf(1, 9).fieldOf("ingredients").forGetter(Forging::ingredients), ItemStack.STRICT_CODEC.fieldOf("result").forGetter(Forging::result)).apply(i, Forging::new));
            private static final StreamCodec<RegistryFriendlyByteBuf, Forging> STREAM = StreamCodec.composite(SizedIngredient.STREAM_CODEC.apply(ByteBufCodecs.list()), Forging::ingredients, ItemStack.STREAM_CODEC, Forging::result, Forging::new);
            @Override public MapCodec<Forging> codec() { return CODEC; }
            @Override public StreamCodec<RegistryFriendlyByteBuf, Forging> streamCodec() { return STREAM; }
        }
    }

    /** Same order on both sides. */
    public static List<RecipeHolder<Forging>> recipes(Level level) { return level.getRecipeManager().getAllRecipesFor(TYPE.get()).stream().sorted(Comparator.comparing(r -> r.id().toString())).toList(); }

    public static final class Station extends Block {
        private static final VoxelShape SHAPE = net.minecraft.world.phys.shapes.Shapes.or(box(1, 0, 1, 15, 4, 15), box(4, 4, 4, 12, 10, 12), box(0, 10, 0, 16, 14, 16));
        Station(Properties p) { super(p); }
        @Override protected VoxelShape getShape(BlockState s, net.minecraft.world.level.BlockGetter l, BlockPos p, CollisionContext c) { return SHAPE; }
        @Override protected InteractionResult useWithoutItem(BlockState s, Level level, BlockPos pos, Player p, BlockHitResult hit) {
            if (!level.isClientSide) p.openMenu(new SimpleMenuProvider((id, inv, x) -> new Menu(id, inv, ContainerLevelAccess.create(level, pos)), Component.translatable("block.vibecraft.vibe_forge")));
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        @Override public void animateTick(BlockState s, Level level, BlockPos pos, net.minecraft.util.RandomSource r) { if (r.nextInt(3) == 0) level.addParticle(r.nextInt(4) == 0 ? VibeMode.PLASMA : VibeMode.ENERGY, pos.getX() + r.nextDouble(), pos.getY() + 1.05, pos.getZ() + r.nextDouble(), 0, 0.02, 0); }
    }

    public static final class Menu extends AbstractContainerMenu {
        private final ContainerLevelAccess access;
        /** Holds the item to strengthen. */
        private final SimpleContainer gear = new SimpleContainer(1);

        Menu(int id, Inventory inv, ContainerLevelAccess access) {
            super(MENU.get(), id);
            this.access = access;
            addSlot(new Slot(gear, 0, 204, 116) { @Override public boolean mayPlace(ItemStack s) { return canStrengthen(s); } @Override public int getMaxStackSize() { return 1; } });
            for (int i = 0; i < 27; i++) addSlot(new Slot(inv, i + 9, 36 + i % 9 * 18, 140 + i / 9 * 18));
            for (int i = 0; i < 9; i++) addSlot(new Slot(inv, i, 36 + i * 18, 198));
        }

        public ItemStack gear() { return gear.getItem(0); }

        @Override public boolean clickMenuButton(Player player, int button) {
            if (!(player instanceof ServerPlayer p)) return true;
            if (button == UPGRADE) return strengthen(p);
            var all = recipes(p.level());
            if (button < 0 || button >= all.size()) return false;
            return craft(p, all.get(button).value());
        }

        private static void take(Inventory inv, SizedIngredient i, int n) {
            for (ItemStack s : inv.items) if (n > 0 && i.ingredient().test(s)) { int k = Math.min(n, s.getCount()); s.shrink(k); n -= k; }
        }

        private boolean craft(ServerPlayer p, Forging r) {
            Inventory inv = p.getInventory();
            if (!p.isCreative()) {
                if (!r.affordable(inv)) return false;
                // Two ingredients could match the same stack: take from a copy first, and only then for real.
                List<ItemStack> before = inv.items.stream().map(ItemStack::copy).toList();
                for (SizedIngredient i : r.ingredients) {
                    if (Forging.count(inv, i) < i.count()) { for (int k = 0; k < before.size(); k++) inv.items.set(k, before.get(k)); return false; }
                    take(inv, i, i.count());
                }
            }
            ItemStack made = r.result.copy();
            made.onCraftedBy(p.level(), p, made.getCount());
            if (!inv.add(made)) p.drop(made, false);
            finish(p);
            return true;
        }

        private boolean strengthen(ServerPlayer p) {
            ItemStack s = gear();
            if (!canStrengthen(s) || power(s) >= MOST_POWER) return false;
            int need = p.isCreative() ? 0 : cost(s);
            if (p.getInventory().countItem(VibeItems.CELL.get()) < need) return false;
            p.getInventory().clearOrCountMatchingItems(i -> i.is(VibeItems.CELL), need, p.inventoryMenu.getCraftSlots());
            s.set(POWER.get(), power(s) + 1);
            gear.setChanged();
            finish(p);
            return true;
        }

        private void finish(ServerPlayer p) {
            broadcastChanges();
            access.execute((l, pos) -> {
                if (!(l instanceof ServerLevel level)) return;
                level.playSound(null, pos, VibeSounds.FORGE.get(), SoundSource.BLOCKS, 1, 1);
                level.sendParticles(VibeMode.PLASMA, pos.getX() + 0.5, pos.getY() + 1.1, pos.getZ() + 0.5, 20, 0.3, 0.1, 0.3, 0);
                level.sendParticles(net.minecraft.core.particles.ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5, pos.getY() + 1.1, pos.getZ() + 0.5, 20, 0.3, 0.2, 0.3, 0.3);
            });
        }

        @Override public ItemStack quickMoveStack(Player p, int index) {
            Slot slot = slots.get(index);
            if (!slot.hasItem()) return ItemStack.EMPTY;
            ItemStack stack = slot.getItem(), before = stack.copy();
            if (index == 0 ? !moveItemStackTo(stack, 1, slots.size(), true) : !moveItemStackTo(stack, 0, 1, false)) return ItemStack.EMPTY;
            if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY); else slot.setChanged();
            return before;
        }
        @Override public void removed(Player p) { super.removed(p); access.execute((l, pos) -> clearContainer(p, gear)); }
        @Override public boolean stillValid(Player p) { return stillValid(access, p, BLOCK.get()); }
    }
}
