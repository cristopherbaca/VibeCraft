package dev.vibecraft.gametest;

import dev.vibecraft.item.Abilities;
import dev.vibecraft.item.Backpack;
import dev.vibecraft.item.Elimination;
import dev.vibecraft.item.GearPolicy;
import dev.vibecraft.item.Navigator;
import dev.vibecraft.item.VibeDevices;
import dev.vibecraft.item.VibeForge;
import dev.vibecraft.item.VibeGear;
import dev.vibecraft.item.VibeItems;
import dev.vibecraft.item.VibeRanged;
import dev.vibecraft.item.VibeShield;
import dev.vibecraft.item.VibeSword;
import dev.vibecraft.item.VibeTools;
import dev.vibecraft.mod.VibeCraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The equipment in a running world: what each item does, and what it must not do. */
@GameTestHolder(VibeCraft.MOD_ID)
@PrefixGameTestTemplate(false)
public final class EquipmentGameTests {
    private EquipmentGameTests() {}

    private static void check(boolean ok, String message) { if (!ok) throw new net.minecraft.gametest.framework.GameTestAssertException(message); }

    /** Like the game's own mock player, which always counts as creative. */
    private static ServerPlayer player(GameTestHelper h, int x, int y, int z, ItemStack held) {
        ServerPlayer p = join(h, 0);
        p.setGameMode(GameType.SURVIVAL);
        Vec3 at = h.absoluteVec(new Vec3(x + 0.5, y, z + 0.5));
        p.moveTo(at.x, at.y, at.z, 0, 0);
        p.setItemInHand(InteractionHand.MAIN_HAND, held);
        return p;
    }

    /** A player without a client: what the server sends goes nowhere, whatever mods are installed. */
    private static ServerPlayer join(GameTestHelper h, int permission) {
        var server = h.getLevel().getServer();
        var cookie = net.minecraft.server.network.CommonListenerCookie.createInitial(new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "gear-test"), false);
        ServerPlayer p = new ServerPlayer(server, h.getLevel(), cookie.gameProfile(), cookie.clientInformation()) { @Override protected int getPermissionLevel() { return permission; } };
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        new io.netty.channel.embedded.EmbeddedChannel(connection);
        p.connection = new net.minecraft.server.network.ServerGamePacketListenerImpl(server, connection, p, cookie) {
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet) { }
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet, net.minecraft.network.PacketSendListener listener) { }
        };
        p.moveTo(h.absoluteVec(new Vec3(8, 2, 4)));
        try { // the list the game hands out cannot be changed
            var players = net.minecraft.server.players.PlayerList.class.getDeclaredField("players");
            players.setAccessible(true);
            @SuppressWarnings("unchecked") var list = (java.util.List<ServerPlayer>) players.get(server.getPlayerList());
            list.add(p);
        } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
        h.getLevel().addNewPlayer(p);
        p.initInventoryMenu();
        return p;
    }

    private static void leave(ServerPlayer p) { p.server.getPlayerList().remove(p); }

    private static void look(ServerPlayer p, Vec3 at) { p.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, at); }

    private static void set(ServerPlayer p, ItemStack s, String ability, String value) { check(Abilities.set(p, s, ability, value), "no ability " + ability + "=" + value + " on " + s); }

    private static void fill(GameTestHelper h, int x0, int y0, int z0, int x1, int y1, int z1, Block b) { for (BlockPos p : BlockPos.betweenClosed(x0, y0, z0, x1, y1, z1)) h.setBlock(p, b); }

    private static int count(GameTestHelper h, int x0, int y0, int z0, int x1, int y1, int z1, Block b) { int n = 0; for (BlockPos p : BlockPos.betweenClosed(x0, y0, z0, x1, y1, z1)) if (h.getBlockState(p).is(b)) n++; return n; }

    private static void useOn(ServerPlayer p, GameTestHelper h, BlockPos at) {
        BlockPos a = h.absolutePos(at);
        ItemStack s = p.getMainHandItem();
        s.useOn(new UseOnContext(p, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(a).add(0, 0.5, 0), Direction.UP, a, false)));
    }

    /** Totem, absorption, resistance and fresh invulnerability: none of it may save the target, and it must die properly. */
    @GameTest(template = "empty", batch = "gear1")
    public static void swordIgnoresDefenses(GameTestHelper h) {
        ServerPlayer p = player(h, 3, 2, 3, VibeGear.SWORD.toStack());
        LivingEntity z = h.spawnWithNoFreeWill(EntityType.ZOMBIE, 5, 2, 5);
        z.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.TOTEM_OF_UNDYING));
        z.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE, 200, 9));
        z.setAbsorptionAmount(1000);
        z.invulnerableTime = 1000;
        int kills = p.getStats().getValue(net.minecraft.stats.Stats.ENTITY_KILLED.get(EntityType.ZOMBIE));
        check(VibeGear.SWORD.get().onLeftClickEntity(p.getMainHandItem(), p, z), "the sword must handle the hit");
        check(z.isDeadOrDying() && z.getHealth() <= 0, "zombie must be dead");
        check(p.getStats().getValue(net.minecraft.stats.Stats.ENTITY_KILLED.get(EntityType.ZOMBIE)) == kills + 1, "the kill must count");

        LivingEntity cow = h.spawnWithNoFreeWill(EntityType.COW, 7, 2, 5);
        set(p, p.getMainHandItem(), "verdict", "off");
        check(!VibeGear.SWORD.get().onLeftClickEntity(p.getMainHandItem(), p, cow) && cow.isAlive(), "switched off it is a normal sword");
        leave(p);
        h.succeed();
    }

    @GameTest(template = "empty", batch = "gear2")
    public static void swordSparesPlayersUnlessAllowed(GameTestHelper h) {
        ServerPlayer a = player(h, 3, 2, 3, VibeGear.SWORD.toStack()), b = player(h, 5, 2, 5, ItemStack.EMPTY);
        try {
            GearPolicy.use(new GearPolicy());
            check(!VibeGear.SWORD.get().onLeftClickEntity(a.getMainHandItem(), a, b), "a player gets a normal hit");
            check(Elimination.eliminate(a, b) == Elimination.Result.PROTECTED && b.isAlive(), "players are protected by default");
            GearPolicy open = new GearPolicy();
            open.eliminatePlayers = true;
            open.eliminatePlayersPermission = 4;
            GearPolicy.use(open);
            check(Elimination.eliminate(a, b) == Elimination.Result.PROTECTED && b.isAlive(), "still not without the permission");
            open.eliminatePlayersPermission = 0;
            check(Elimination.eliminate(a, b) == Elimination.Result.ELIMINATED && b.isDeadOrDying(), "allowed by the server");
        } finally { GearPolicy.use(new GearPolicy()); leave(a); leave(b); }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "gear3")
    public static void swordBeamAndSlash(GameTestHelper h) {
        ServerPlayer p = player(h, 3, 2, 3, VibeGear.SWORD.toStack());
        LivingEntity far = h.spawnWithNoFreeWill(EntityType.ZOMBIE, 3, 2, 24), near = h.spawnWithNoFreeWill(EntityType.SKELETON, 3, 2, 8), behind = h.spawnWithNoFreeWill(EntityType.ZOMBIE, 10, 2, 2);
        look(p, near.getEyePosition());
        check(VibeSword.slash(h.getLevel(), p, p.getMainHandItem()) == 1 && near.isDeadOrDying() && far.isAlive() && behind.isAlive(), "the slash takes what is close and in front");
        look(p, far.getEyePosition());
        check(VibeSword.beam(h.getLevel(), p, p.getMainHandItem()) >= 1 && far.isDeadOrDying() && behind.isAlive(), "the beam reaches far, but only ahead");
        leave(p);
        h.succeed();
    }

    @GameTest(template = "empty", batch = "gear4", timeoutTicks = 100)
    public static void pickaxeAreaVeinAndProtection(GameTestHelper h) {
        ServerPlayer p = player(h, 6, 2, 3, VibeItems.PICKAXE.toStack());
        ItemStack tool = p.getMainHandItem();
        fill(h, 3, 2, 6, 9, 8, 6, Blocks.STONE);
        h.setBlock(5, 4, 6, Blocks.SPAWNER);
        h.setBlock(7, 4, 6, Blocks.CHEST);
        for (int i = 0; i < 6; i++) h.setBlock(14 + i, 2 + i % 2, 6 + i / 2, Blocks.DIAMOND_ORE);
        fill(h, 14, 2, 6, 19, 2, 6, Blocks.DIAMOND_ORE);
        set(p, tool, "area", "5x5");
        set(p, tool, "vein", "on");
        set(p, tool, "drops", "silk_touch");
        look(p, Vec3.atCenterOf(h.absolutePos(new BlockPos(6, 5, 6))));
        check(p.gameMode.destroyBlock(h.absolutePos(new BlockPos(6, 5, 6))), "stone breaks");
        check(p.gameMode.destroyBlock(h.absolutePos(new BlockPos(14, 2, 6))), "ore breaks");
        h.runAfterDelay(20, () -> {
            check(count(h, 3, 2, 6, 9, 8, 6, Blocks.STONE) == 49 - 25, "5x5 without spawner and chest, stone left " + count(h, 3, 2, 6, 9, 8, 6, Blocks.STONE));
            h.assertBlockPresent(Blocks.SPAWNER, 5, 4, 6);
            h.assertBlockPresent(Blocks.CHEST, 7, 4, 6);
            check(count(h, 12, 2, 4, 22, 4, 10, Blocks.DIAMOND_ORE) == 0, "the whole vein goes");
            check(!h.getLevel().getEntitiesOfClass(ItemEntity.class, h.getBounds().inflate(8), i -> i.getItem().is(Items.DIAMOND_ORE)).isEmpty(), "Silk Touch keeps the ore, dropped " + h.getLevel().getEntitiesOfClass(ItemEntity.class, h.getBounds().inflate(8)).stream().map(i -> i.getItem().toString()).toList() + " with " + tool.getTagEnchantments());
            check(!tool.isDamaged(), "never wears out");
            leave(p);
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "gear5", timeoutTicks = 100)
    public static void axeFellsTreesButNotHouses(GameTestHelper h) {
        ServerPlayer p = player(h, 6, 2, 3, VibeTools.AXE.toStack());
        for (int y = 2; y < 7; y++) { h.setBlock(6, y, 6, Blocks.OAK_LOG); h.setBlock(16, y, 6, Blocks.OAK_LOG); }
        for (BlockPos b : BlockPos.betweenClosed(5, 6, 5, 7, 8, 7)) if (h.getBlockState(b).isAir()) h.setBlock(b, Blocks.OAK_LEAVES.defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.DISTANCE, Math.max(1, Math.abs(b.getX() - 6) + Math.abs(b.getZ() - 6) + Math.max(0, b.getY() - 6))));
        p.gameMode.destroyBlock(h.absolutePos(new BlockPos(6, 2, 6)));
        p.gameMode.destroyBlock(h.absolutePos(new BlockPos(16, 2, 6)));
        h.runAfterDelay(20, () -> {
            check(count(h, 4, 2, 4, 8, 9, 8, Blocks.OAK_LOG) == 0, "tree felled");
            check(count(h, 4, 2, 4, 8, 9, 8, Blocks.OAK_LEAVES) == 0, "crown gone, left " + count(h, 4, 2, 4, 8, 9, 8, Blocks.OAK_LEAVES));
            check(count(h, 16, 2, 6, 16, 8, 6, Blocks.OAK_LOG) == 4, "a pillar without leaves loses one log");
            leave(p);
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "gear6")
    public static void hoeAndShears(GameTestHelper h) {
        ServerPlayer p = player(h, 6, 2, 2, VibeTools.HOE.toStack());
        fill(h, 3, 1, 5, 9, 1, 11, Blocks.DIRT);
        useOn(p, h, new BlockPos(6, 1, 8));
        check(count(h, 3, 1, 5, 9, 1, 11, Blocks.FARMLAND) == 49, "tills the field, got " + count(h, 3, 1, 5, 9, 1, 11, Blocks.FARMLAND));
        for (int x = 3; x < 10; x++) h.setBlock(x, 2, 8, Blocks.WHEAT);
        p.setShiftKeyDown(true);
        useOn(p, h, new BlockPos(6, 1, 8));
        p.setShiftKeyDown(false);
        check(((CropBlock) Blocks.WHEAT).isMaxAge(h.getBlockState(new BlockPos(6, 2, 8))), "sneaking grows it");
        useOn(p, h, new BlockPos(6, 1, 8));
        check(count(h, 3, 2, 8, 9, 2, 8, Blocks.WHEAT) == 7 && h.getBlockState(new BlockPos(6, 2, 8)).getValue(CropBlock.AGE) == 0, "harvested and replanted");
        check(!h.getLevel().getEntitiesOfClass(ItemEntity.class, h.getBounds().inflate(8), i -> i.getItem().is(Items.WHEAT)).isEmpty(), "wheat dropped");

        ItemStack shears = VibeTools.SHEARS.toStack();
        p.setItemInHand(InteractionHand.MAIN_HAND, shears);
        var one = h.spawnWithNoFreeWill(EntityType.SHEEP, 14, 2, 8);
        var two = h.spawnWithNoFreeWill(EntityType.SHEEP, 17, 2, 8);
        shears.interactLivingEntity(p, one, InteractionHand.MAIN_HAND);
        check(one.isSheared() && two.isSheared(), "the whole herd");
        leave(p);
        h.succeed();
    }

    @GameTest(template = "empty", batch = "gear7", timeoutTicks = 200)
    public static void shovelShapesTerrainAndUndoes(GameTestHelper h) {
        ServerPlayer p = player(h, 6, 5, 2, VibeTools.SHOVEL.toStack());
        GearPolicy open = new GearPolicy();
        open.buildPermission = 0;
        GearPolicy.use(open);
        fill(h, 4, 1, 6, 12, 1, 14, Blocks.DIRT);
        fill(h, 6, 2, 8, 8, 4, 10, Blocks.DIRT);
        set(p, p.getMainHandItem(), "terrain", "flatten");
        useOn(p, h, new BlockPos(8, 1, 10));
        boolean[] undone = {false};
        int[] settled = {0};
        h.succeedWhen(() -> {
            if (!undone[0]) {
                h.assertTrue(count(h, 4, 2, 6, 12, 5, 14, Blocks.DIRT) == 0 && VibeCraft.service().current() == null, "hill not flat yet");
                p.server.getCommands().performPrefixedCommand(p.createCommandSourceStack().withPermission(4), "vibe undo");
                undone[0] = true;
            }
            h.assertTrue(count(h, 6, 2, 8, 8, 4, 10, Blocks.DIRT) == 27, "hill not back yet");
            h.assertTrue(++settled[0] > 20, "the undo is finishing"); // the next test needs the service
            GearPolicy.use(new GearPolicy());
            leave(p);
        });
    }

    @GameTest(template = "empty", batch = "gear8", timeoutTicks = 100)
    public static void boltsHitAndTeleport(GameTestHelper h) {
        ServerPlayer p = player(h, 3, 2, 3, VibeRanged.CROSSBOW.toStack());
        LivingEntity z = h.spawnWithNoFreeWill(EntityType.ZOMBIE, 3, 2, 12);
        look(p, z.getEyePosition());
        VibeRanged.CROSSBOW.get().use(h.getLevel(), p, InteractionHand.MAIN_HAND);
        ItemStack bow = VibeRanged.BOW.toStack();
        h.runAfterDelay(15, () -> {
            check(z.isDeadOrDying(), "a bolt of 22 damage kills a zombie, health " + z.getHealth());
            fill(h, 1, 1, 20, 6, 6, 20, Blocks.STONE);
            look(p, Vec3.atCenterOf(h.absolutePos(new BlockPos(3, 3, 20))));
            p.setItemInHand(InteractionHand.MAIN_HAND, bow);
            set(p, bow, "bolt", "teleport");
            bow.getItem().releaseUsing(bow, h.getLevel(), p, bow.getUseDuration(p) - 20);
        });
        h.runAfterDelay(45, () -> {
            check(p.getZ() > h.absolutePos(new BlockPos(3, 2, 15)).getZ(), "the bow brings its owner along, z " + p.getZ());
            check(count(h, 1, 1, 20, 6, 6, 20, Blocks.STONE) == 36, "and breaks nothing");
            leave(p);
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "gear9", timeoutTicks = 100)
    public static void shieldBlocksAndReflects(GameTestHelper h) {
        ServerPlayer p = player(h, 6, 2, 6, VibeShield.SHIELD.toStack());
        LivingEntity z = h.spawnWithNoFreeWill(EntityType.ZOMBIE, 6, 2, 4); // behind the player
        h.runAfterDelay(65, () -> { // a player who just joined cannot be hurt
        p.startUsingItem(InteractionHand.MAIN_HAND);
        float before = p.getHealth(), zombie = z.getHealth();
        p.invulnerableTime = 0;
        check(!p.hurt(p.damageSources().mobAttack(z), 10) && p.getHealth() == before, "blocked from behind");
        check(z.getHealth() < zombie, "thrown back");
        check(!p.hurt(p.damageSources().explosion(z, z), 40) && p.getHealth() == before, "explosions too");
        p.stopUsingItem();
        VibeShield.raise(h.getLevel(), p);
        check(VibeShield.hasBarrier(p) && !p.hurt(p.damageSources().magic(), 10), "the barrier protects without holding it up");
        leave(p);
        h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "gear10", timeoutTicks = 200)
    public static void gauntletStaffAndWand(GameTestHelper h) {
        ServerPlayer p = player(h, 6, 2, 3, VibeDevices.GAUNTLET.toStack());
        GearPolicy open = new GearPolicy();
        open.buildPermission = 0;
        GearPolicy.use(open);
        var cow = h.spawn(EntityType.COW, 6, 2, 9);
        look(p, cow.getBoundingBox().getCenter());
        VibeDevices.GAUNTLET.get().use(h.getLevel(), p, InteractionHand.MAIN_HAND);
        check(p.isUsingItem(), "holds the cow");
        p.setXRot(-60);
        for (int i = 0; i < 5; i++) VibeDevices.GAUNTLET.get().onUseTick(h.getLevel(), p, p.getMainHandItem(), 100 - i);
        check(cow.getDeltaMovement().y > 0.2, "the cow must rise");
        p.stopUsingItem();
        cow.discard();

        ItemStack wand = VibeDevices.WAND.toStack();
        p.setItemInHand(InteractionHand.MAIN_HAND, wand);
        p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.GOLD_BLOCK));
        useOn(p, h, new BlockPos(10, 2, 10));
        useOn(p, h, new BlockPos(12, 4, 12));
        VibeDevices.Wand.act(p, "fill");
        int[] step = {0};
        h.succeedWhen(() -> {
            h.assertTrue(VibeCraft.service().current() == null, "still building");
            if (step[0] == 0) {
                h.assertTrue(count(h, 10, 2, 10, 12, 4, 12, Blocks.GOLD_BLOCK) == 27, "not filled");
                VibeDevices.Wand.act(p, "copy");
                set(p, wand, "build", "paste");
                useOn(p, h, new BlockPos(20, 1, 20));
                step[0] = 1;
                h.fail("pasting");
            }
            h.assertTrue(count(h, 20, 2, 20, 22, 4, 22, Blocks.GOLD_BLOCK) == 27, "not pasted");
            h.assertTrue(++step[0] > 20, "the job is finishing");
            check(p.getOffhandItem().getCount() == 1, "the example block stays");
            GearPolicy.use(new GearPolicy());
            leave(p);
        });
    }

    /** Pages, no nesting, no duplication through a copied item, and the contents survive the item. */
    @GameTest(template = "empty", batch = "gear11")
    public static void backpackKeepsItemsOnce(GameTestHelper h) {
        ItemStack pack = Backpack.BACKPACK.toStack();
        ServerPlayer p = player(h, 6, 2, 3, pack);
        Backpack.open(p, pack);
        var menu = (Backpack.Menu) p.containerMenu;
        p.getInventory().setItem(9, new ItemStack(Items.DIAMOND, 64));
        p.getInventory().setItem(10, Backpack.BACKPACK.toStack());
        menu.quickMoveStack(p, 54);
        menu.quickMoveStack(p, 55);
        check(p.getInventory().getItem(9).isEmpty() && menu.getSlot(0).getItem().getCount() == 64, "diamonds move in");
        check(p.getInventory().getItem(10).is(Backpack.BACKPACK), "no backpack inside a backpack");
        check(menu.clickMenuButton(p, 7) && menu.getSlot(0).getItem().isEmpty(), "another page is empty");
        check(!menu.clickMenuButton(p, 8), "there are eight pages");
        ItemStack twin = pack.copy();
        p.closeContainer();
        p.setItemInHand(InteractionHand.MAIN_HAND, twin);
        Backpack.open(p, twin);
        check(p.containerMenu.getSlot(0).getItem().getCount() == 64, "a copy shows the same contents");
        p.containerMenu.quickMoveStack(p, 0);
        p.closeContainer();
        Backpack.open(p, twin);
        check(p.containerMenu.getSlot(0).getItem().isEmpty() && p.getInventory().countItem(Items.DIAMOND) == 64, "taken once, gone once");
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        check(!p.containerMenu.stillValid(p), "closes when the backpack is given away");
        p.closeContainer();
        leave(p);
        h.succeed();
    }

    @GameTest(template = "empty", batch = "gear12")
    public static void forgeTakesExactlyWhatItNeeds(GameTestHelper h) {
        h.setBlock(6, 2, 6, VibeForge.BLOCK.get());
        ServerPlayer p = player(h, 6, 2, 4, ItemStack.EMPTY);
        h.useBlock(new BlockPos(6, 2, 6), p);
        check(p.containerMenu instanceof VibeForge.Menu, "opens");
        var menu = (VibeForge.Menu) p.containerMenu;
        var all = VibeForge.recipes(h.getLevel());
        int bow = -1;
        for (int i = 0; i < all.size(); i++) if (all.get(i).value().result().is(VibeRanged.BOW)) bow = i;
        check(bow >= 0 && !menu.clickMenuButton(p, bow), "nothing for nothing");
        p.getInventory().add(new ItemStack(VibeItems.INGOT.get(), 3));
        p.getInventory().add(new ItemStack(VibeItems.CELL.get(), 4));
        check(!menu.clickMenuButton(p, bow) && p.getInventory().countItem(VibeItems.INGOT.get()) == 3, "without the bow nothing is taken");
        p.getInventory().add(new ItemStack(Items.BOW));
        check(menu.clickMenuButton(p, bow) && p.getInventory().countItem(VibeRanged.BOW.get()) == 1, "made");
        check(p.getInventory().countItem(VibeItems.INGOT.get()) == 1 && p.getInventory().countItem(VibeItems.CELL.get()) == 2 && p.getInventory().countItem(Items.BOW) == 0, "exactly the ingredients");
        ItemStack made = p.getInventory().items.stream().filter(s -> s.is(VibeRanged.BOW)).findFirst().orElseThrow();
        menu.getSlot(0).set(made.copyAndClear());
        check(menu.clickMenuButton(p, VibeForge.UPGRADE) && VibeForge.power(menu.gear()) == 1 && p.getInventory().countItem(VibeItems.CELL.get()) == 0, "strengthened for two cells");
        check(!menu.clickMenuButton(p, VibeForge.UPGRADE), "the next step costs four");
        p.closeContainer();
        check(p.getInventory().countItem(VibeRanged.BOW.get()) == 1, "the item comes back");
        leave(p);
        h.succeed();
    }

    @GameTest(template = "empty", batch = "gear13")
    public static void navigatorRemembersAndReturns(GameTestHelper h) {
        ServerPlayer p = player(h, 6, 2, 3, Navigator.COMPASS.toStack());
        Navigator.act(p, new Navigator.Action("add", 0, "Home"));
        BlockPos home = p.blockPosition();
        Vec3 away = h.absoluteVec(new Vec3(20.5, 2, 20.5));
        p.teleportTo(away.x, away.y, away.z);
        BlockPos there = p.blockPosition();
        Navigator.act(p, new Navigator.Action("go", 0, ""));
        check(p.blockPosition().equals(home), "travels home, is at " + p.blockPosition() + " not " + home);
        Navigator.act(p, new Navigator.Action("back", 0, ""));
        check(p.blockPosition().equals(there), "and back");
        Navigator.act(p, new Navigator.Action("go", 99, ""));
        Navigator.act(p, new Navigator.Action("remove", 0, ""));
        check(Navigator.places(p.getMainHandItem()).points().isEmpty() && Navigator.places(p.getMainHandItem()).target() == null, "forgotten");
        leave(p);
        h.succeed();
    }

    /** A program outside the game: refused without the key, builds with it, and its work can be undone. */
    @GameTest(template = "empty", batch = "mcp", timeoutTicks = 1400)
    public static void outsideProgramUsesTheTools(GameTestHelper h) {
        var server = h.getLevel().getServer();
        var service = VibeCraft.service();
        ServerPlayer[] admin = {null};
        var done = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try (var mcp = new dev.vibecraft.mcp.ExternalMcp(server, service, false, 0, "test-key")) {
                BlockPos a = h.absolutePos(new BlockPos(8, 2, 8));
                String place = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\"run_commands\",\"arguments\":{\"commands\":[\"setblock " + a.getX() + " " + a.getY() + " " + a.getZ() + " minecraft:gold_block\"]}}}";
                check(post(mcp.address(), "wrong", place).statusCode() == 401, "a wrong key is refused");
                String list = post(mcp.address(), "test-key", "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}").body();
                check(list.contains("run_commands") && list.contains("inputSchema"), "lists the tools");
                check(post(mcp.address(), "test-key", place).body().contains("administrator has to be"), "nobody in the world to work for");
                server.submit(() -> { admin[0] = join(h, 4); }).get();
                String answer = post(mcp.address(), "test-key", place).body();
                check(answer.contains("\"isError\":false"), "the call works: " + answer);
                check(service.current() != null, "the session is the running task");
                check(server.submit(() -> h.getBlockState(new BlockPos(8, 2, 8)).is(Blocks.GOLD_BLOCK)).get(), "no block after " + answer);
                return true;
            } catch (Exception e) { throw new IllegalStateException(e); }
        });
        h.succeedWhen(() -> {
            h.assertTrue(done.isDone(), "still talking");
            check(done.join(), "the block must be there");
            h.assertTrue(service.current() == null, "the session must end");
            leave(admin[0]);
        });
    }

    private static java.net.http.HttpResponse<String> post(String url, String key, String body) throws Exception {
        return java.net.http.HttpClient.newHttpClient().send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(url)).timeout(java.time.Duration.ofSeconds(20)).header("Authorization", "Bearer " + key).header("Content-Type", "application/json")
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString(body)).build(), java.net.http.HttpResponse.BodyHandlers.ofString());
    }

    /** What a changed client could send: unknown abilities, other slots, no permission. */
    @GameTest(template = "empty", batch = "gear14")
    public static void abilitiesAreCheckedOnTheServer(GameTestHelper h) {
        ServerPlayer p = player(h, 6, 2, 3, VibeGear.SWORD.toStack());
        ItemStack s = p.getMainHandItem();
        int slot = p.getInventory().selected;
        for (var bad : new Abilities.Change[]{new Abilities.Change(-1, "", ""), new Abilities.Change(999, "", ""), new Abilities.Change(slot, "flight", "on"), new Abilities.Change(slot, "attack", "nuke")}) Abilities.change(p, bad);
        check(Abilities.get(s, "attack").equals("shockwave") && Abilities.get(s, "flight").isEmpty(), "nothing changed");
        Abilities.change(p, new Abilities.Change(slot, "", ""));
        check(Abilities.get(s, "attack").equals("slash"), "the mode key switches the main ability");
        try {
            GearPolicy strict = new GearPolicy();
            strict.abilityPermission = 2;
            GearPolicy.use(strict);
            Abilities.change(p, new Abilities.Change(slot, "", ""));
            check(Abilities.get(s, "attack").equals("slash"), "administrators can lock abilities");
        } finally { GearPolicy.use(new GearPolicy()); }
        leave(p);
        h.succeed();
    }

    @GameTest(template = "empty", batch = "gear15", timeoutTicks = 100)
    public static void vibeModeNeedsTheSetAndSwitchesOff(GameTestHelper h) {
        ServerPlayer p = player(h, 6, 2, 3, ItemStack.EMPTY);
        p.setItemSlot(EquipmentSlot.CHEST, VibeGear.CHESTPLATE.toStack());
        check(!dev.vibecraft.item.VibeMode.isActive(p), "one piece is not a set");
        p.setItemSlot(EquipmentSlot.HEAD, VibeGear.HELMET.toStack());
        p.setItemSlot(EquipmentSlot.LEGS, VibeGear.LEGGINGS.toStack());
        p.setItemSlot(EquipmentSlot.FEET, VibeGear.BOOTS.toStack());
        dev.vibecraft.item.VibeMode.tick(p);
        check(dev.vibecraft.item.VibeMode.isActive(p) && p.mayFly(), "active");
        h.runAfterDelay(65, () -> {
        p.invulnerableTime = 0;
        check(!p.hurt(p.damageSources().lava(), 100), "lava does nothing");
        p.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.WITHER, 200));
        check(!p.hasEffect(net.minecraft.world.effect.MobEffects.WITHER), "no bad effects");
        Abilities.change(p, new Abilities.Change(38, "vibe_mode", ""));
        dev.vibecraft.item.VibeMode.tick(p);
        check(!dev.vibecraft.item.VibeMode.isActive(p), "the key switches it off");
        p.invulnerableTime = 0;
        p.hurt(p.damageSources().generic(), 1000);
        check(p.isDeadOrDying() || p.getHealth() < p.getMaxHealth(), "then the wearer can be hurt");
        leave(p);
        h.succeed();
        });
    }
}
