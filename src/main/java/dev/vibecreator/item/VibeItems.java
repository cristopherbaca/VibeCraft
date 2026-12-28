package dev.vibecreator.item;

import dev.vibecreator.ui.Selections;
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

/** Crafting materials, the pickaxe, the glowing block and the Blueprint Tablet. */
public final class VibeItems {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(dev.vibecreator.mod.VibeCreator.MOD_ID);

    public static final DeferredItem<Item> CORE = VibeCreatorGear.ITEMS.register("vibe_core", () -> new Item(new Item.Properties().rarity(Rarity.EPIC).fireResistant()));
    public static final DeferredItem<Item> INGOT = VibeCreatorGear.ITEMS.register("vibe_ingot", () -> new Item(new Item.Properties().rarity(Rarity.RARE).fireResistant()));
    public static final DeferredBlock<Block> BLOCK = BLOCKS.register("vibe_block", () -> new Block(BlockBehaviour.Properties.of().strength(5, 1200).requiresCorrectToolForDrops().sound(SoundType.NETHERITE_BLOCK).lightLevel(s -> 12)));
    public static final DeferredItem<BlockItem> BLOCK_ITEM = VibeCreatorGear.ITEMS.register("vibe_block", () -> new BlockItem(BLOCK.get(), new Item.Properties().rarity(Rarity.RARE).fireResistant()));
    public static final DeferredItem<Pickaxe> PICKAXE = VibeCreatorGear.ITEMS.register("vibecreator_pickaxe", Pickaxe::new);
    public static final DeferredItem<Tablet> TABLET = VibeCreatorGear.ITEMS.register("blueprint_tablet", Tablet::new);

    private VibeItems() {}

    static void register(IEventBus modBus) {
        BLOCKS.addAlias(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("vibebuilding", "vibe_block"), net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(dev.vibecreator.mod.VibeCreator.MOD_ID, "vibe_block"));
        BLOCKS.register(modBus);
        NeoForge.EVENT_BUS.addListener(Pickaxe::dig);
    }

    /** Breaks anything breakable at once; sneaking digs 3 by 3. */
    public static final class Pickaxe extends PickaxeItem {
        private static boolean digging;

        Pickaxe() { super(Tiers.NETHERITE, VibeCreatorGear.properties().attributes(createAttributes(Tiers.NETHERITE, 20, 0))); }

        @Override public float getDestroySpeed(ItemStack stack, BlockState state) { return 100_000; }
        @Override public boolean isCorrectToolForDrops(ItemStack stack, BlockState state) { return true; }

        /** An event rather than mineBlock, which the game skips in creative mode. */
        private static void dig(BlockEvent.BreakEvent e) {
            if (digging || !(e.getPlayer() instanceof ServerPlayer p) || !p.isShiftKeyDown() || !p.getMainHandItem().is(PICKAXE)) return;
            BlockPos pos = e.getPos();
            Direction.Axis through = p.pick(p.blockInteractionRange() + 2, 1, false) instanceof BlockHitResult hit ? hit.getDirection().getAxis() : p.getDirection().getAxis();
            digging = true; // destroyBlock fires this event again for every neighbour
            try {
                for (BlockPos n : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1)))
                    if (!n.equals(pos) && n.get(through) == pos.get(through) && p.level().getBlockState(n).getDestroySpeed(p.level(), n) >= 0) p.gameMode.destroyBlock(n.immutable());
            } finally { digging = false; }
        }

        @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
            lines.add(VibeCreatorGear.rainbow("Instant mining"));
            lines.add(VibeCreatorGear.hint("sneak_dig"));
            lines.add(VibeCreatorGear.AUTHOR);
        }
    }

    /** Opens the Claude window, and marks where to build. */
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
                else p.getServer().getCommands().performPrefixedCommand(p.createCommandSourceStack(), "claude");
            }
            return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
        }

        @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
            for (String k : List.of("tablet_block", "tablet_air", "tablet_sneak")) lines.add(VibeCreatorGear.hint(k).copy().withStyle(ChatFormatting.GRAY));
        }
    }
}
