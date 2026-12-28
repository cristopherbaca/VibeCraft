package dev.vibecraft.item;

import dev.vibecraft.ui.Selections;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;

/** Crafting materials, the glowing block and the Blueprint Tablet. */
public final class VibeItems {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(dev.vibecraft.mod.VibeCraft.MOD_ID);

    public static final DeferredItem<Item> CORE = VibeGear.ITEMS.register("vibe_core", () -> new Item(new Item.Properties().rarity(Rarity.RARE).fireResistant()));
    public static final DeferredItem<Item> INGOT = VibeGear.ITEMS.register("vibe_ingot", () -> new Item(new Item.Properties().rarity(Rarity.RARE).fireResistant()));
    public static final DeferredItem<Item> SHARD = material("vibe_shard", Rarity.UNCOMMON), CRYSTAL = material("vibe_crystal", Rarity.RARE), ALLOY = material("vibe_alloy", Rarity.RARE),
            CELL = material("vibe_energy_cell", Rarity.RARE), ESSENCE = material("vibe_essence", Rarity.RARE), ENERGY_CORE = material("vibe_energy_core", Rarity.RARE);
    private static DeferredItem<Item> material(String name, Rarity rarity) { return VibeGear.ITEMS.register(name, () -> new Item(new Item.Properties().rarity(rarity).fireResistant())); }
    public static final DeferredBlock<Block> BLOCK = BLOCKS.register("vibe_block", () -> new Block(BlockBehaviour.Properties.of().strength(5, 1200).requiresCorrectToolForDrops().sound(SoundType.NETHERITE_BLOCK).lightLevel(s -> 12)));
    public static final DeferredItem<BlockItem> BLOCK_ITEM = VibeGear.ITEMS.register("vibe_block", () -> new BlockItem(BLOCK.get(), new Item.Properties().rarity(Rarity.RARE).fireResistant()));
    public static final DeferredItem<VibeTools.Pickaxe> PICKAXE = VibeGear.ITEMS.register("vibe_pickaxe", VibeTools.Pickaxe::new);
    public static final DeferredItem<Tablet> TABLET = VibeGear.ITEMS.register("blueprint_tablet", Tablet::new);

    private VibeItems() {}

    static void register(IEventBus modBus) {
        for (String old : List.of("vibecreator", "vibebuilding")) BLOCKS.addAlias(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(old, "vibe_block"), net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(dev.vibecraft.mod.VibeCraft.MOD_ID, "vibe_block"));
        BLOCKS.register(modBus);
    }

    /** Opens the chat window, and marks where to build. */
    public static final class Tablet extends Item {
        Tablet() { super(new Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON)); }

        @Override
        public InteractionResult useOn(UseOnContext c) {
            if (c.getPlayer() instanceof ServerPlayer p && !(p instanceof FakePlayer)) Selections.click(p, c.getClickedPos());
            return InteractionResult.sidedSuccess(c.getLevel().isClientSide);
        }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            if (player instanceof ServerPlayer p && !(p instanceof FakePlayer)) {
                if (p.isShiftKeyDown()) Selections.clear(p);
                else p.getServer().getCommands().performPrefixedCommand(p.createCommandSourceStack(), "vibe");
            }
            return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
        }

        @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
            for (String k : List.of("tablet_block", "tablet_air", "tablet_sneak")) lines.add(VibeGear.hint(k).copy().withStyle(ChatFormatting.GRAY));
        }
    }
}
