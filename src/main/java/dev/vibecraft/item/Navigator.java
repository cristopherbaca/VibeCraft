package dev.vibecraft.item;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.vibecraft.mod.VibeCraft;
import dev.vibecraft.ui.ClientHooks;
import io.netty.buffer.ByteBuf;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderSet;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** World Navigator: a compass that remembers places, finds structures and brings you there. */
public final class Navigator extends Item {
    private static final int MOST = 24;

    public record Point(String name, GlobalPos pos) {
        static final Codec<Point> CODEC = RecordCodecBuilder.create(i -> i.group(Codec.STRING.fieldOf("name").forGetter(Point::name), GlobalPos.CODEC.fieldOf("pos").forGetter(Point::pos)).apply(i, Point::new));
        static final StreamCodec<ByteBuf, Point> STREAM = StreamCodec.composite(ByteBufCodecs.STRING_UTF8, Point::name, GlobalPos.STREAM_CODEC, Point::pos, Point::new);
    }

    /** @param selected index of the point the needle shows, or -1 @param back where the last teleport started */
    public record Places(List<Point> points, int selected, Optional<GlobalPos> back) {
        public static final Places NONE = new Places(List.of(), -1, Optional.empty());
        static final Codec<Places> CODEC = RecordCodecBuilder.create(i -> i.group(Point.CODEC.listOf().fieldOf("points").forGetter(Places::points), Codec.INT.fieldOf("selected").forGetter(Places::selected), GlobalPos.CODEC.optionalFieldOf("back").forGetter(Places::back)).apply(i, Places::new));
        static final StreamCodec<ByteBuf, Places> STREAM = StreamCodec.composite(Point.STREAM.apply(ByteBufCodecs.list()), Places::points, ByteBufCodecs.INT, Places::selected, ByteBufCodecs.optional(GlobalPos.STREAM_CODEC), Places::back, Places::new);
        public Point target() { return selected >= 0 && selected < points.size() ? points.get(selected) : null; }
    }

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Places>> PLACES = Abilities.COMPONENTS.register("places", () -> DataComponentType.<Places>builder().persistent(Places.CODEC).networkSynchronized(Places.STREAM).build());
    public static final DeferredItem<Navigator> COMPASS = VibeGear.ITEMS.register("vibe_compass", Navigator::new);
    /** Structures offered in the screen; a name matches every structure whose id contains it. */
    public static final List<String> STRUCTURES = List.of("village", "stronghold", "mansion", "monument", "ancient_city", "trial_chambers", "pillager_outpost", "ruined_portal", "fortress", "bastion", "end_city");

    Navigator() { super(VibeGear.properties()); }

    /** Nothing to listen to, but the call loads this class, and that registers the compass. */
    static void register() {}

    public static Places places(ItemStack s) { return s.getOrDefault(PLACES.get(), Places.NONE); }

    /** The screen opens on the player's own side; what it asks for comes back as {@link Action}. */
    @Override public InteractionResultHolder<ItemStack> use(Level level, Player p, InteractionHand hand) {
        if (level.isClientSide) ClientHooks.openNavigator();
        return InteractionResultHolder.sidedSuccess(p.getItemInHand(hand), level.isClientSide);
    }

    @Override public void appendHoverText(ItemStack s, TooltipContext c, List<Component> lines, TooltipFlag f) {
        VibeRanged.lore(lines, s, "compass", "compass_use");
        Point t = places(s).target();
        if (t != null) lines.add(2, Component.literal("➤ " + t.name).withStyle(ChatFormatting.WHITE));
    }

    /** Client to server. "backpack" opens a carried backpack; the others work on the compass in hand. */
    public record Action(String what, int index, String text) implements CustomPacketPayload {
        public static final Type<Action> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(VibeCraft.MOD_ID, "gear_action"));
        public static final StreamCodec<ByteBuf, Action> CODEC = StreamCodec.composite(ByteBufCodecs.stringUtf8(16), Action::what, ByteBufCodecs.VAR_INT, Action::index, ByteBufCodecs.stringUtf8(64), Action::text, Action::new);
        @Override public Type<Action> type() { return TYPE; }
    }

    public static void act(Player player, Action a) {
        if (!(player instanceof ServerPlayer p) || p.isSpectator()) return;
        if (a.what.equals("backpack")) { Backpack.openCarried(p); return; }
        ItemStack s = p.getMainHandItem().is(COMPASS) ? p.getMainHandItem() : p.getOffhandItem();
        if (!s.is(COMPASS)) return;
        Places all = places(s);
        List<Point> points = new ArrayList<>(all.points);
        boolean known = a.index >= 0 && a.index < points.size();
        switch (a.what) {
            case "add" -> {
                if (points.size() >= MOST) return;
                String name = a.text.strip();
                points.add(new Point(name.isEmpty() ? "#" + (points.size() + 1) : name.substring(0, Math.min(32, name.length())), GlobalPos.of(p.level().dimension(), p.blockPosition())));
                s.set(PLACES.get(), new Places(List.copyOf(points), all.selected < 0 ? 0 : all.selected, all.back));
                p.serverLevel().playSound(null, p.blockPosition(), VibeSounds.WAYPOINT.get(), SoundSource.PLAYERS, 0.7f, 1);
            }
            case "remove" -> {
                if (!known) return;
                points.remove(a.index);
                s.set(PLACES.get(), new Places(List.copyOf(points), a.index == all.selected ? -1 : a.index < all.selected ? all.selected - 1 : all.selected, all.back));
            }
            case "select" -> { if (known) s.set(PLACES.get(), new Places(all.points, a.index, all.back)); }
            case "go" -> { if (known) go(p, s, points.get(a.index).pos); }
            case "back" -> all.back.ifPresent(b -> go(p, s, b));
            case "death" -> p.getLastDeathLocation().ifPresentOrElse(d -> go(p, s, d), () -> ToolJobs.say(p, Component.translatable("message.vibecraft.no_death")));
            case "find" -> find(p, s, a.text);
            default -> { }
        }
    }

    private static void go(ServerPlayer p, ItemStack s, GlobalPos to) {
        ServerLevel level = p.server.getLevel(to.dimension());
        if (level == null) return;
        if (!p.server.isSingleplayerOwner(p.getGameProfile()) && !p.hasPermissions(GearPolicy.get().teleportPermission)) { ToolJobs.say(p, Component.translatable("message.vibecraft.not_allowed")); return; }
        Places all = places(s);
        s.set(PLACES.get(), new Places(all.points, all.selected, Optional.of(GlobalPos.of(p.level().dimension(), p.blockPosition()))));
        Vec3 at = safe(level, to.pos());
        p.stopRiding();
        p.teleportTo(level, at.x, at.y, at.z, p.getYRot(), p.getXRot());
        p.resetFallDistance();
        level.playSound(null, p.blockPosition(), VibeSounds.TELEPORT.get(), SoundSource.PLAYERS, 1, 1);
    }

    /** The nearest place above or at the target where a player fits. */
    private static Vec3 safe(ServerLevel level, BlockPos to) {
        level.getChunk(to);
        BlockPos.MutableBlockPos b = to.mutable();
        for (int i = 0; i < 40 && b.getY() < level.getMaxBuildHeight() - 2; i++, b.move(0, 1, 0))
            if (level.getBlockState(b).getCollisionShape(level, b).isEmpty() && level.getBlockState(b.above()).getCollisionShape(level, b.above()).isEmpty() && !level.getFluidState(b).is(net.minecraft.tags.FluidTags.LAVA)) return Vec3.atBottomCenterOf(b);
        return Vec3.atBottomCenterOf(to);
    }

    private static void find(ServerPlayer p, ItemStack s, String what) {
        if (!STRUCTURES.contains(what) || p.getCooldowns().isOnCooldown(s.getItem())) return;
        p.getCooldowns().addCooldown(s.getItem(), 60); // the search loads world data
        ServerLevel level = p.serverLevel();
        var kinds = level.registryAccess().registryOrThrow(Registries.STRUCTURE).holders().filter(h -> h.key().location().getPath().contains(what)).toList();
        var hit = kinds.isEmpty() ? null : level.getChunkSource().getGenerator().findNearestMapStructure(level, HolderSet.direct(kinds), p.blockPosition(), 50, false);
        if (hit == null) { ToolJobs.say(p, Component.translatable("message.vibecraft.not_found")); return; }
        BlockPos at = hit.getFirst();
        int y = level.dimensionType().hasCeiling() ? 70 : Math.max(level.getMinBuildHeight() + 1, level.getChunk(at).getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX() & 15, at.getZ() & 15) + 1);
        List<Point> points = new ArrayList<>(places(s).points);
        if (points.size() >= MOST) points.removeFirst();
        points.add(new Point(what.replace('_', ' '), GlobalPos.of(level.dimension(), at.atY(y))));
        s.set(PLACES.get(), new Places(List.copyOf(points), points.size() - 1, places(s).back));
        ToolJobs.say(p, Component.translatable("message.vibecraft.found", what.replace('_', ' '), (int) Math.sqrt(at.distToLowCornerSqr(p.getX(), at.getY(), p.getZ()))));
    }
}
