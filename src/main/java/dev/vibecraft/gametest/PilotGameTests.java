package dev.vibecraft.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.vibecraft.agent.AgentTask;
import dev.vibecraft.agent.PilotService;
import dev.vibecraft.ai.ToolRunner;
import dev.vibecraft.item.VibeGear;
import dev.vibecraft.mod.VibeCraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.concurrent.CompletableFuture;

/** Runs the AI's tools in a real server. Only the AI's decisions are scripted; everything else is the real path. */
@GameTestHolder(VibeCraft.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PilotGameTests {
    private interface Script { void run(Session s) throws Exception; }

    private record Session(PilotService service, AgentTask task, ToolRunner tools, BlockPos o) {
        String p(int x, int y, int z) { return "[" + (o.getX() + x) + "," + (o.getY() + y) + "," + (o.getZ() + z) + "]"; }
        String box(int a, int b, int c, int d, int e, int f) { return "from:" + p(a, b, c) + ",to:" + p(d, e, f); }

        JsonObject ok(String tool, String args) {
            ToolRunner.Result r = tools.run(tool, JsonParser.parseString("{" + args + "}").getAsJsonObject());
            VibeCraft.LOGGER.info("[test] {} -> {}", tool, r.text().substring(0, Math.min(700, r.text().length())));
            check(!r.error(), tool + ": " + r.text());
            return JsonParser.parseString(r.text()).getAsJsonObject();
        }

        String error(String tool, String args) {
            ToolRunner.Result r = tools.run(tool, JsonParser.parseString("{" + args + "}").getAsJsonObject());
            check(r.error(), tool + " should have failed but returned " + r.text());
            return r.text();
        }

        void plan() { ok("submit_plan", "type:'test',description:'test'," + box(0, 0, 0, 5, 5, 5) + ",stages:['a'],verification:['b']"); }

        long count(String id) throws Exception {
            return task.level.getServer().submit(() -> BlockPos.betweenClosedStream(o, o.offset(31, 18, 31))
                    .filter(q -> BuiltInRegistries.BLOCK.getKey(task.level.getBlockState(q).getBlock()).toString().equals(id)).count()).get();
        }

        void undo() throws Exception {
            CompletableFuture<Void> done = new CompletableFuture<>();
            service.finish(task);
            task.level.getServer().submit(() -> {
                try { service.undo(() -> done.complete(null)); } catch (Exception e) { done.completeExceptionally(e); }
            }).get();
            done.get();
        }
    }

    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

    private static void run(GameTestHelper h, Script script) { run(h, h.absolutePos(new BlockPos(0, 1, 0)), script); }

    private static void run(GameTestHelper h, BlockPos o, Script script) {
        PilotService service = VibeCraft.service();
        AgentTask task = service.newTask(h.getLevel(), o, Direction.SOUTH, false, m -> { });
        CompletableFuture<Void> f = new CompletableFuture<>();
        Thread.ofPlatform().daemon().start(() -> {
            try { script.run(new Session(service, task, service.runner(task), o)); f.complete(null); }
            catch (Throwable e) { VibeCraft.LOGGER.error("[test] failed", e); f.completeExceptionally(e); }
        });
        h.succeedWhen(() -> {
            // Failing right here would only make succeedWhen try again, so fail from the next tick.
            if (f.isCompletedExceptionally()) h.runAfterDelay(1, () -> h.fail(String.valueOf(f.exceptionNow().getMessage())));
            h.assertTrue(f.isDone() && !f.isCompletedExceptionally(), "not finished");
        });
    }

    @GameTest(template = "empty", timeoutTicks = 20000, batch = "a")
    public static void platformAndUndo(GameTestHelper h) {
        run(h, s -> {
            String args = s.box(1, 1, 1, 5, 1, 5) + ",block:'minecraft:stone'";
            check(s.error("fill_region", args).contains("submit_plan"), "building must need a plan");
            s.plan();
            check(s.ok("fill_region", args).get("placed").getAsInt() == 25, "25 blocks");
            check(s.count("minecraft:stone") == 25, "25 stone in the world");
            s.undo();
            check(s.count("minecraft:stone") == 0, "undo must restore everything");
        });
    }

    @GameTest(template = "empty", timeoutTicks = 20000, batch = "b")
    public static void badInputIsRejected(GameTestHelper h) {
        run(h, s -> {
            s.plan();
            String at = "',at:[" + s.p(1, 1, 1) + "]}]";
            for (String bad : new String[]{"nosuchmod:thing", "minecraft:oak_stairs[facing=sideways]"}) s.error("place_blocks_batch", "blocks:[{block:'" + bad + at);
            s.error("place_blocks_batch", "blocks:[{block:'minecraft:stone',at:[[29000000,64,0]]}]");
            s.error("run_command", "command:'op me'");
            if (!ModList.get().isLoaded("create")) {
                s.error("place_blocks_batch", "blocks:[{block:'create:shaft" + at);
                check(s.error("check_kinetics", "").contains("Unknown tool"), "Create tools must be absent without Create");
            }
        });
    }

    @GameTest(template = "empty", timeoutTicks = 20000, batch = "c")
    public static void cancelStopsBuilding(GameTestHelper h) {
        run(h, s -> {
            s.plan();
            Thread.ofPlatform().daemon().start(() -> {
                try { while (s.task.level.getServer().submit(() -> s.task.history.size()).get() == 0) Thread.onSpinWait(); } catch (Exception ignored) { }
                s.task.cancel();
            });
            s.error("fill_region", s.box(0, 0, 0, 31, 18, 31) + ",block:'minecraft:glass'");
            int n = s.task.level.getServer().submit(() -> s.task.history.size()).get();
            check(n > 0 && n < 32 * 19 * 32, "must stop part-way, changed " + n);
            s.undo();
            check(s.count("minecraft:glass") == 0, "undo after cancel");
        });
    }

    @GameTest(template = "empty", timeoutTicks = 20000, batch = "f")
    public static void schematicRoundTrip(GameTestHelper h) {
        run(h, s -> {
            s.plan();
            String name = "gametest-" + System.nanoTime();
            s.ok("fill_region", s.box(1, 1, 1, 3, 2, 3) + ",block:'minecraft:bricks'");
            s.ok("save_schematic", "name:'" + name + "'," + s.box(1, 1, 1, 3, 2, 3));
            try {
                s.ok("place_schematic", "name:'" + name + "',at:" + s.p(10, 1, 10));
                check(s.count("minecraft:bricks") == 36, "original and copy");
                s.error("place_schematic", "name:'../../secret',at:" + s.p(1, 1, 1));
            } finally { java.nio.file.Files.delete(net.neoforged.fml.loading.FMLPaths.GAMEDIR.get().resolve("schematics/" + name + ".nbt")); }
        });
    }

    /** Every block of every installed mod must be describable, whatever addons are present. */
    @GameTest(template = "empty", timeoutTicks = 200000, batch = "g")
    public static void discoversEverythingInstalled(GameTestHelper h) {
        run(h, s -> {
            String mods = s.tools.run("get_available_mods", new JsonObject()).text();
            VibeCraft.LOGGER.info("[test] mods {}", mods);
            for (var e : JsonParser.parseString(mods).getAsJsonArray()) {
                JsonObject m = e.getAsJsonObject();
                if (m.get("id").getAsString().equals("aeronautics")) check(m.get("create_addon").getAsBoolean(), "Aeronautics is a Create addon");
            }
            var ids = BuiltInRegistries.BLOCK.keySet().stream().map(Object::toString).toList();
            int refused = 0;
            for (int i = 0; i < ids.size(); i += 20) {
                String list = String.join("','", ids.subList(i, Math.min(i + 20, ids.size())));
                ToolRunner.Result r = s.tools.run("get_block_details", JsonParser.parseString("{blocks:['" + list + "']}").getAsJsonObject());
                check(!r.error(), list + ": " + r.text());
                for (var b : JsonParser.parseString(r.text()).getAsJsonArray()) if (b.getAsJsonObject().has("error")) refused++;
            }
            VibeCraft.LOGGER.info("[test] described {} blocks, {} refused", ids.size(), refused);
            check(refused < 40, "too many blocks refused: " + refused);
        });
    }

    @GameTest(template = "empty", batch = "h")
    public static void commandSyntax(GameTestHelper h) {
        java.util.List<String> replies = new java.util.ArrayList<>();
        var server = h.getLevel().getServer();
        var out = new net.minecraft.commands.CommandSource() {
            @Override public void sendSystemMessage(net.minecraft.network.chat.Component m) { replies.add(m.getString()); }
            @Override public boolean acceptsSuccess() { return true; }
            @Override public boolean acceptsFailure() { return true; }
            @Override public boolean shouldInformAdmins() { return false; }
        };
        String[][] cases = {{"claude status", "Provider:"}, {"claude help", "Commands:"}, {"claude palette", "minecraft"}, {"claude cancel", "Nothing is running"}, {"claude undo", ""},
                {"claude \"Build a \\\"big\\\" house, with 3 rooms!\"", "not set up"}, {"claude inspect \"what is this?\"", "not set up"}, {"claude build a house", "[VibeCraft]"}, {"claude \"open", "[VibeCraft]"}, {"vibe status", "Provider:"}, {"vibecraft help", "Commands:"}, {"vibe connections", "No AI"}, {"vibe use nothing", "no connection"}, {"vibe private \"hi\"", "not set up"}};
        for (String[] c : cases) {
            replies.clear();
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSource(out).withLevel(h.getLevel()), c[0]);
            VibeCraft.LOGGER.info("[test] /{} -> {}", c[0], replies);
            check(!replies.isEmpty() && replies.getFirst().toLowerCase().contains(c[1].toLowerCase()), c[0] + " -> " + replies);
        }
        replies.clear();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSource(out).withPermission(0), "claude status");
        check(replies.stream().noneMatch(r -> r.contains("Provider")), "players without permission must be refused");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "i")
    public static void vibecraftSetIsOverpowered(GameTestHelper h) {
        var p = h.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        var hit = h.getLevel().damageSources().generic();
        var slots = net.minecraft.world.entity.EquipmentSlot.values();
        var set = java.util.Map.of("HEAD", VibeGear.HELMET.toStack(), "CHEST", VibeGear.CHESTPLATE.toStack(), "LEGS", VibeGear.LEGGINGS.toStack(), "FEET", VibeGear.BOOTS.toStack());
        for (var slot : slots) if (set.containsKey(slot.name())) p.setItemSlot(slot, set.get(slot.name()));
        dev.vibecraft.item.VibeMode.tick(p);
        check(p.mayFly() && p.getMaxHealth() == 100, "flight and 100 health");
        p.tickCount = 20;
        dev.vibecraft.item.VibeMode.tick(p);
        p.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        int swing = 0;
        while (p.swinging && swing < 50) { p.aiStep(); swing++; }
        VibeCraft.LOGGER.info("[test] arm swing lasts {} ticks", swing);
        check(p.hasEffect(net.minecraft.world.effect.MobEffects.NIGHT_VISION) && swing >= 6, "the arm swing must stay visible, lasted " + swing);
        check(!p.hurt(hit, 1000) && p.isAlive(), "nothing may hurt the wearer");
        p.kill();
        p.hurt(h.getLevel().damageSources().fellOutOfWorld(), Float.MAX_VALUE);
        p.die(hit);
        dev.vibecraft.item.Elimination.eliminate(h.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL), p);
        check(p.isAlive() && p.getHealth() > 0, "not even /kill, the void or the sword");
        p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, net.minecraft.world.item.ItemStack.EMPTY);
        dev.vibecraft.item.VibeMode.tick(p);
        check(p.mayFly() && p.getMaxHealth() == 20, "health ends with the set, the boots still fly");
        p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.FEET, net.minecraft.world.item.ItemStack.EMPTY);
        dev.vibecraft.item.VibeMode.tick(p);
        check(!p.mayFly(), "flight must end with the boots");
        for (var type : java.util.List.of(net.minecraft.world.entity.EntityType.WARDEN, net.minecraft.world.entity.EntityType.WITHER, net.minecraft.world.entity.EntityType.IRON_GOLEM)) {
            var mob = h.spawn(type, 5, 2, 5);
            if (mob instanceof net.minecraft.world.entity.boss.wither.WitherBoss w) w.setInvulnerableTicks(200); // still charging up: immune to normal hits
            check(VibeGear.SWORD.get().onLeftClickEntity(VibeGear.SWORD.toStack(), p, mob) && mob.isDeadOrDying(), "one hit must kill " + type);
            mob.discard();
        }
        h.succeed();
    }

    /** A real AI request. Off by default because it uses the developer's own plan: ./gradlew runGameTestServer -Plive */
    @GameTest(template = "empty", timeoutTicks = Integer.MAX_VALUE / 2, batch = "live")
    public static void livePlatform(GameTestHelper h) {
        if (!Boolean.getBoolean("vibecraft.live")) { h.succeed(); return; }
        run(h, s -> {
            var backend = new dev.vibecraft.ai.ClaudeCodeBackend();
            String prompt = "Build a 5 by 5 platform of minecraft:stone, one block thick, with its lowest corner at " + s.p(2, 3, 2) + ". Nothing else.";
            String answer = backend.run(new dev.vibecraft.ai.AiBackend.Request(s.service.systemPrompt(s.task), prompt, s.service.config.model, "low", 25), s.tools, s.task::isCancelled);
            VibeCraft.LOGGER.info("[test] live answer: {}", answer);
            check(s.count("minecraft:stone") == 25, "the AI must have placed exactly 25 stone");
        });
    }

    @GameTest(template = "empty", timeoutTicks = 20000, batch = "d")
    public static void mechanicalPressWorks(GameTestHelper h) {
        if (!ModList.get().isLoaded("create")) { h.succeed(); return; }
        run(h, s -> {
            s.plan();
            s.ok("place_blocks_batch", "blocks:[{block:'create:depot',at:[" + s.p(5, 1, 5) + "]},{block:'create:mechanical_press[facing=east]',at:[" + s.p(5, 3, 5) + "]},{block:'create:shaft[axis=x]',at:["
                    + s.p(6, 3, 5) + "]},{block:'create:creative_motor[facing=west]',at:[" + s.p(7, 3, 5) + "]}]");
            s.ok("set_block_setting", "pos:" + s.p(7, 3, 5) + ",value:128");
            JsonObject k = s.ok("check_kinetics", s.box(4, 1, 4, 8, 4, 6));
            check(k.getAsJsonArray("turning").size() == 3 && k.getAsJsonArray("not_turning").isEmpty(), "everything must turn: " + k);
            s.ok("use_item_on_block", "pos:" + s.p(5, 1, 5) + ",item:'minecraft:iron_ingot'");
            s.task.sleepTicks(100);
            String data = s.ok("get_block_entity", "pos:" + s.p(5, 1, 5)).toString();
            check(data.contains("create:iron_sheet"), "the press must have made a sheet: " + data);
            s.undo();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 20000, batch = "j")
    public static void beltIsMadeInTwoClicks(GameTestHelper h) {
        if (!ModList.get().isLoaded("create")) { h.succeed(); return; }
        run(h, s -> {
            s.plan();
            s.ok("place_blocks_batch", "blocks:[{block:'create:shaft[axis=z]',at:[" + s.p(5, 2, 5) + "," + s.p(9, 2, 5) + "]}]");
            for (int x : new int[]{5, 9}) s.ok("use_item_on_block", "pos:" + s.p(x, 2, 5) + ",item:'create:belt_connector'");
            check(s.count("create:belt") == 5, "a belt of 5, got " + s.count("create:belt"));
            s.undo();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 20000, batch = "k")
    public static void dangerousCallsAreStopped(GameTestHelper h) {
        run(h, s -> {
            s.plan();
            s.error("fill_region", "from:[-1100000000,64,0],to:[1100000000,64,0],block:'minecraft:stone'");
            s.error("inspect_region", "from:[-2147483647,0,0],to:[2147483647,0,0]");
            s.ok("fill_region", s.box(1, 1, 1, 1, 1, 1) + ",block:'minecraft:stone'");
            check(s.error("inspect_region", "from:[" + (s.o.getX() + 250) + ",64," + s.o.getZ() + "],to:[" + (s.o.getX() + 251) + ",64," + s.o.getZ() + "]").contains("not loaded"), "far chunks must be refused");
        });
    }

    @GameTest(template = "empty", batch = "l")
    public static void everythingCanBeCrafted(GameTestHelper h) {
        var made = new java.util.HashSet<String>();
        for (var r : h.getLevel().getRecipeManager().getAllRecipesFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING)) {
            if (!r.id().getNamespace().equals(VibeCraft.MOD_ID)) continue;
            check(r.value().getIngredients().stream().filter(x -> !x.isEmpty()).allMatch(x -> x.getItems().length > 0 && !x.getItems()[0].is(net.minecraft.world.item.Items.BARRIER)), r.id() + " has unknown ingredients");
            made.add(BuiltInRegistries.ITEM.getKey(r.value().getResultItem(h.getLevel().registryAccess()).getItem()).getPath());
        }
        for (var r : dev.vibecraft.item.VibeForge.recipes(h.getLevel())) {
            check(r.value().ingredients().stream().allMatch(x -> x.ingredient().getItems().length > 0 && !x.ingredient().getItems()[0].is(net.minecraft.world.item.Items.BARRIER)), r.id() + " has unknown ingredients");
            made.add(BuiltInRegistries.ITEM.getKey(r.value().result().getItem()).getPath());
        }
        for (var id : BuiltInRegistries.ITEM.keySet()) if (id.getNamespace().equals(VibeCraft.MOD_ID)) check(made.contains(id.getPath()), "no recipe for " + id);
        check(h.getLevel().getServer().getAdvancements().get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(VibeCraft.MOD_ID, "full_set")) != null, "advancements must load");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "n")
    public static void tabletPickaxeAndBlink(GameTestHelper h) {
        var p = net.neoforged.neoforge.common.util.FakePlayerFactory.get(h.getLevel(), new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "tester"));
        p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        try {
            for (int x = 4; x <= 8; x++) for (int y = 1; y <= 5; y++) h.setBlock(x, y, 8, net.minecraft.world.level.block.Blocks.STONE);
            p.moveTo(h.absoluteVec(new net.minecraft.world.phys.Vec3(6.5, 1.9, 5.5)));
            p.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, h.absoluteVec(new net.minecraft.world.phys.Vec3(6.5, 3.5, 8)));

            dev.vibecraft.ui.Selections.click(p, h.absolutePos(new BlockPos(8, 1, 8)));
            check(dev.vibecraft.ui.Selections.of(p) == null, "one corner is not an area");
            dev.vibecraft.ui.Selections.click(p, h.absolutePos(new BlockPos(4, 5, 8)));
            var area = dev.vibecraft.ui.Selections.of(p);
            check(area != null && area.max().subtract(area.min()).equals(new BlockPos(4, 4, 0)), "two corners make an area");
            dev.vibecraft.ui.Selections.clear(p);
            check(dev.vibecraft.ui.Selections.of(p) == null, "cleared");
            dev.vibecraft.item.VibeItems.TABLET.get().use(h.getLevel(), p, net.minecraft.world.InteractionHand.MAIN_HAND); // a machine must not crash the game

            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, dev.vibecraft.item.VibeItems.PICKAXE.toStack());
            p.setShiftKeyDown(true);
            p.gameMode.destroyBlock(h.absolutePos(new BlockPos(6, 3, 8)));
            int left = 0;
            for (int x = 4; x <= 8; x++) for (int y = 1; y <= 5; y++) if (!h.getBlockState(new BlockPos(x, y, 8)).isAir()) left++;
            check(left == 16, "3x3 must be dug out of 25, left " + left);

            h.setBlock(6, 3, 12, net.minecraft.world.level.block.Blocks.STONE);
            p.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, h.absoluteVec(new net.minecraft.world.phys.Vec3(6.5, 3.5, 12)));
            BlockPos to = BlockPos.containing(dev.vibecraft.item.VibeSword.blinkTarget(p));
            check(to.equals(h.absolutePos(new BlockPos(6, 3, 11))), "blink must land in front of the block, was " + h.relativePos(to));
        } finally { p.discard(); }
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 40000, batch = "o")
    public static void hugeSiteIsLoadedAndBuilt(GameTestHelper h) {
        run(h, s -> {
            int x = s.o.getX(), z = s.o.getZ(), y = s.o.getY() + 1;
            String far = "[" + (x + 300) + "," + y + "," + z + "]", end = "[" + (x + 420) + "," + (y + 1) + "," + (z + 120) + "]";
            check(s.error("inspect_region", "from:" + far + ",to:" + far).contains("not loaded"), "not loaded before the plan");
            check(s.error("submit_plan", "type:'x',description:'x',from:[" + (x - 512) + "," + y + "," + (z - 512) + "],to:[" + (x + 512) + "," + y + "," + (z + 512) + "],stages:['a'],verification:['b']").contains("smaller site"), "absurd sites are refused");
            s.ok("submit_plan", "type:'x',description:'x',from:" + far + ",to:" + end + ",stages:['a'],verification:['b']");
            s.ok("fill_region", "from:[" + (x + 300) + "," + y + "," + z + "],to:[" + (x + 420) + "," + (y + 5) + "," + (z + 120) + "],block:'minecraft:stone'"); // 87,846 blocks
            check(s.ok("inspect_region", "from:" + far + ",to:" + end + ",summary_only:true").toString().contains("29282"), "all of it must be there");
            s.undo();
        });
    }

    /** The first result of run_commands. */
    private static JsonObject command(Session s, String command) {
        return s.ok("run_commands", "commands:['" + command + "']").getAsJsonArray("results").get(0).getAsJsonObject();
    }

    private static void refused(Session s, String command, String why) {
        JsonObject r = command(s, command);
        check(!r.get("ok").getAsBoolean() && r.get("output").getAsString().contains(why), command + " must be refused: " + r);
    }

    @GameTest(template = "empty", timeoutTicks = 20000, batch = "p")
    public static void commandsRunAndUndo(GameTestHelper h) {
        run(h, s -> {
            var server = s.task.level.getServer();
            String at = (s.o.getX() + 2) + " " + (s.o.getY() + 1) + " " + (s.o.getZ() + 2), to = (s.o.getX() + 4) + " " + (s.o.getY() + 1) + " " + (s.o.getZ() + 4);
            JsonObject time = command(s, "/time query daytime");
            check(time.get("ok").getAsBoolean() && time.get("output").getAsString().contains("time is"), "output must come back: " + time);
            check(!command(s, "nosuchcommand").get("ok").getAsBoolean(), "a wrong command must fail");
            for (String admin : new String[]{"op someone", "stop", "ban someone"}) refused(s, admin, "administration");
            check(!command(s, "execute run op someone").get("ok").getAsBoolean() && server.getPlayerList().getOps().isEmpty(), "nor through execute");
            for (String name : dev.vibecraft.command.ClaudeCommand.NAMES) refused(s, name + " confirm", "for the player");
            check(!command(s, "execute run claude status").get("ok").getAsBoolean(), "nor /claude through execute");
            refused(s, "execute run fill " + at + " " + to + " minecraft:stone", "directly");

            check(command(s, "fill " + at + " " + to + " minecraft:gold_block").get("ok").getAsBoolean() && s.count("minecraft:gold_block") == 9, "fill works without a plan");
            check(command(s, "summon minecraft:cow " + at + " {CustomName:\\'\"Berta\"\\'}").get("ok").getAsBoolean(), "summon works");
            JsonObject found = s.ok("find_entities", "radius:32,type:'minecraft:cow'");
            check(found.toString().contains("Berta"), "the cow must be found: " + found);

            Thread.ofPlatform().daemon().start(() -> { try { while (!s.task.isWaiting()) Thread.sleep(20); s.task.answer("no"); } catch (InterruptedException ignored) { } });
            refused(s, "kill @e[type=minecraft:cow,name=Berta]", "did not allow");
            s.undo();
            check(s.count("minecraft:gold_block") == 0, "undo must restore what a command filled");
            check(s.ok("find_entities", "radius:32,type:'minecraft:cow'").getAsJsonArray("nearest").isEmpty(), "undo must remove what was summoned");
        });
    }

    @GameTest(template = "empty", timeoutTicks = 20000, batch = "q")
    public static void lookupsAndInspection(GameTestHelper h) {
        run(h, s -> {
            check(s.ok("get_command_help", "command:'effect give'").toString().contains("<effect>"), "syntax");
            String all = s.ok("get_command_help", "").toString();
            check(all.contains("\"summon\"") && !all.contains("\"op\"") && !all.contains("\"claude\"") && !all.contains("\"vibe\""), "only what the AI may use: " + all);
            for (String r : new String[]{"item','diamond_sword", "entity_type','ender_dragon", "mob_effect','slow_falling", "enchantment','sharpness", "worldgen/biome','cherry", "worldgen/structure','village", "dimension','the_end", "sound_event','bell", "particle_type','heart", "attribute','scale", "potion','healing"})
                check(s.ok("search_registry", "registry:'" + r.replace("','", "',query:'") + "'").get("found").getAsInt() > 0, r);
            check(s.error("get_player_status", "").contains("No player"), "the console has no inventory");

            AgentTask look = s.service.newTask(s.task.level, s.o, Direction.SOUTH, true, m -> { });
            Session reader = new Session(s.service, look, s.service.runner(look), s.o);
            refused(reader, "time set day", "inspection");
            check(command(reader, "time query daytime").get("ok").getAsBoolean(), "looking is allowed");
            command(s, "time add 0");
            check(s.task.history.isEmpty() && s.task.history.commands() == 1, "commands without blocks are still remembered for undo");
        });
    }

    @GameTest(template = "empty", batch = "r")
    public static void oldItemsKeepWorking(GameTestHelper h) {
        for (var e : java.util.Map.of("vibebuilding:vibecoded_helmet", VibeGear.HELMET.get(), "vibebuilding:vibecoded_sword", VibeGear.SWORD.get(), "createpilot:claude_boots", VibeGear.BOOTS.get(),
                "vibebuilding:vibecoded_pickaxe", dev.vibecraft.item.VibeItems.PICKAXE.get(), "vibebuilding:vibe_ingot", dev.vibecraft.item.VibeItems.INGOT.get(),
                "vibecreator:vibecreator_chestplate", VibeGear.CHESTPLATE.get(), "vibecreator:vibecreator_sword", VibeGear.SWORD.get(), "vibecreator:vibe_core", dev.vibecraft.item.VibeItems.CORE.get()).entrySet())
            check(BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(e.getKey())) == e.getValue(), e.getKey() + " must become " + e.getValue());
        for (String old : new String[]{"vibecreator", "vibebuilding"}) check(BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse(old + ":vibe_block")) == dev.vibecraft.item.VibeItems.BLOCK.get(), "placed blocks too");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "s")
    public static void supermanSmashesAndPunches(GameTestHelper h) {
        var level = h.getLevel();
        var p = net.neoforged.neoforge.common.util.FakePlayerFactory.get(level, new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "clark"));
        p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        try {
            for (int x = 2; x <= 14; x++) for (int y = 1; y <= 9; y++) for (int z = 8; z <= 10; z++) h.setBlock(x, y, z, net.minecraft.world.level.block.Blocks.STONE);
            BlockPos chest = new BlockPos(8, 5, 8), bedrock = new BlockPos(8, 5, 9);
            h.setBlock(chest, net.minecraft.world.level.block.Blocks.CHEST);
            ((net.minecraft.world.level.block.entity.ChestBlockEntity) level.getBlockEntity(h.absolutePos(chest))).setItem(0, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND, 5));
            h.setBlock(bedrock, net.minecraft.world.level.block.Blocks.BEDROCK);
            p.moveTo(h.absoluteVec(new net.minecraft.world.phys.Vec3(8.5, 4.5, 5.5)));
            var south = new net.minecraft.world.phys.Vec3(0, 0, 4);
            check(dev.vibecraft.item.Superman.path(p, new net.minecraft.world.phys.Vec3(0, 0, -2)).isEmpty(), "open air has nothing to clear");
            var path = new java.util.ArrayList<>(dev.vibecraft.item.Superman.path(p, south));
            check(path.size() > 20 && !path.contains(h.absolutePos(bedrock)), "a hole through the wall, but not the bedrock: " + path.size());
            var request = new dev.vibecraft.item.SmashPayload(south, path);

            p.getAbilities().flying = true;
            check(dev.vibecraft.item.Superman.smash(p, request) == 0 && h.getBlockState(new BlockPos(8, 4, 8)).is(net.minecraft.world.level.block.Blocks.STONE), "no superforce without the armor");
            p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, VibeGear.HELMET.toStack());
            p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, VibeGear.CHESTPLATE.toStack());
            p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.LEGS, VibeGear.LEGGINGS.toStack());
            p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.FEET, VibeGear.BOOTS.toStack());
            check(!p.tryToStartFallFlying(), "there is no separate elytra mode any more");
            check(dev.vibecraft.item.Superman.smash(p, new dev.vibecraft.item.SmashPayload(new net.minecraft.world.phys.Vec3(0, 0, Double.NaN), path)) == 0, "nonsense speeds are refused");
            check(dev.vibecraft.item.Superman.smash(p, new dev.vibecraft.item.SmashPayload(south, java.util.List.of(p.blockPosition().offset(100, 0, 0)))) == 0, "nothing far away");

            int broken = dev.vibecraft.item.Superman.smash(p, request);
            check(broken == path.size() && h.getBlockState(new BlockPos(8, 4, 8)).isAir() && h.getBlockState(chest).isAir() && !h.getBlockState(bedrock).isAir(), "wall and chest gone, bedrock stays: " + broken);
            check(dev.vibecraft.item.Superman.path(p, south).isEmpty() || !h.getBlockState(bedrock).isAir(), "the way is free");
            int diamonds = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(h.absolutePos(chest)).inflate(6), e -> e.getItem().is(net.minecraft.world.item.Items.DIAMOND)).stream().mapToInt(e -> e.getItem().getCount()).sum();
            check(diamonds == 5, "a smashed chest drops what it held: " + diamonds);

            // Diagonal flight through solid rock, moved the way the game moves players.
            for (var way : java.util.List.of(new net.minecraft.world.phys.Vec3(0.3, -2.3, 3.2), new net.minecraft.world.phys.Vec3(2.5, 2.2, 2.2), new net.minecraft.world.phys.Vec3(-2.8, -2, 2))) {
                for (BlockPos q : BlockPos.betweenClosed(12, 1, 12, 26, 16, 26)) h.setBlock(q, net.minecraft.world.level.block.Blocks.STONE);
                for (BlockPos q : BlockPos.betweenClosed(19, 8, 19, 19, 9, 19)) h.setBlock(q, net.minecraft.world.level.block.Blocks.AIR);
                p.moveTo(h.absoluteVec(new net.minecraft.world.phys.Vec3(19.5, 8.1, 19.5)));
                var from = p.position();
                dev.vibecraft.item.Superman.smash(p, new dev.vibecraft.item.SmashPayload(way, new java.util.ArrayList<>(dev.vibecraft.item.Superman.path(p, way))));
                p.move(net.minecraft.world.entity.MoverType.SELF, way);
                check(p.position().distanceTo(from.add(way)) < 0.01, "nothing may stop the flight " + way + ", got " + p.position().subtract(from));
            }

            BlockPos hit = h.absolutePos(new BlockPos(3, 3, 8));
            int hole = dev.vibecraft.item.Superman.crater(p, hit, Direction.NORTH);
            check(hole > 20, "a fist leaves a crater: " + hole);
            check(dev.vibecraft.item.Superman.crater(p, hit.above(5), Direction.NORTH) == 0, "holding the button must not hit every tick");
            var zombie = h.spawn(net.minecraft.world.entity.EntityType.ZOMBIE, 8, 5, 3);
            dev.vibecraft.item.Superman.launch(p, zombie, new net.minecraft.world.phys.Vec3(0, 0, -1));
            check(zombie.isAlive() && zombie.getHealth() < 20 && zombie.getDeltaMovement().z < -2, "a punch hurts and sends flying: " + zombie.getDeltaMovement());
            zombie.discard();
        } finally { p.discard(); }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "m")
    public static void shockwaveSparesFriends(GameTestHelper h) {
        var p = h.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        p.setPos(h.absoluteVec(new net.minecraft.world.phys.Vec3(8, 2, 8)));
        var zombie = h.spawn(net.minecraft.world.entity.EntityType.ZOMBIE, 5, 2, 5);
        var cow = h.spawn(net.minecraft.world.entity.EntityType.COW, 6, 2, 5);
        dev.vibecraft.item.VibeSword.shockwave(h.getLevel(), p);
        check(zombie.isDeadOrDying() && !cow.isDeadOrDying(), "monsters only");
        cow.discard();
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 20000, batch = "e")
    public static void vehicleAssemblesAndMoves(GameTestHelper h) {
        if (!ModList.get().isLoaded("aeronautics")) { h.succeed(); return; }
        // Game tests sit millions of blocks out, where single-precision physics moves in half-block steps. Fly near the origin.
        for (int x = -3; x <= 4; x++) for (int z = -8; z <= 4; z++) h.getLevel().setChunkForced(x, z, true);
        run(h, new BlockPos(0, 60, 0), s -> {
            s.plan();
            s.ok("fill_region", s.box(14, 8, 12, 16, 8, 18) + ",block:'minecraft:oak_planks'");
            s.ok("fill_region", s.box(9, 8, 14, 13, 8, 15) + ",block:'create:white_sail[facing=up]'");
            s.ok("copy_structure", s.box(9, 8, 14, 13, 8, 15) + ",to_corner:" + s.p(17, 8, 14) + ",mirror:'x'");
            s.ok("place_blocks_batch", "blocks:[{block:'create:creative_motor[facing=north]',at:[" + s.p(15, 9, 12) + "]},{block:'aeronautics:wooden_propeller[facing=north]',at:[" + s.p(15, 9, 11)
                    + "]},{block:'simulated:physics_assembler[face=floor]',at:[" + s.p(15, 9, 16) + "]}]");
            s.ok("set_block_setting", "pos:" + s.p(15, 9, 12) + ",value:256");
            s.ok("apply_honey_glue", s.box(9, 8, 11, 21, 9, 18));
            JsonObject a = s.ok("analyze_vehicle", "assembler:" + s.p(15, 9, 16));
            check(a.get("blocks").getAsInt() == 44 && a.get("horizontal_lift_sails").getAsInt() == 20, "44 blocks with 20 lifting sails: " + a);
            String id = s.ok("assemble_vehicle", "assembler:" + s.p(15, 9, 16)).get("vehicle").getAsString();
            JsonObject m = s.ok("inspect_vehicle", "ticks:60,vehicle:'" + id + "'");
            s.ok("inspect_vehicle", "ticks:60,vehicle:'" + id + "'");
            check(m.get("turning").getAsInt() >= 2, "motor and propeller must turn: " + m);
            check(Math.abs(m.getAsJsonArray("moved").get(2).getAsDouble()) > 1, "the propeller must push the vehicle along its axis: " + m);
            s.undo();
            check(s.error("inspect_vehicle", "vehicle:'" + id + "'").contains("no longer exists"), "undo must remove the vehicle");
            check(s.count("minecraft:oak_planks") == 0, "undo must not leave blocks behind");
        });
    }
}
