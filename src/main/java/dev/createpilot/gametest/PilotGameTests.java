package dev.createpilot.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.createpilot.agent.AgentTask;
import dev.createpilot.agent.PilotService;
import dev.createpilot.ai.ToolRunner;
import dev.createpilot.item.VibecodedGear;
import dev.createpilot.mod.CreatePilot;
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
@GameTestHolder(CreatePilot.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PilotGameTests {
    private interface Script { void run(Session s) throws Exception; }

    private record Session(PilotService service, AgentTask task, ToolRunner tools, BlockPos o) {
        String p(int x, int y, int z) { return "[" + (o.getX() + x) + "," + (o.getY() + y) + "," + (o.getZ() + z) + "]"; }
        String box(int a, int b, int c, int d, int e, int f) { return "from:" + p(a, b, c) + ",to:" + p(d, e, f); }

        JsonObject ok(String tool, String args) {
            ToolRunner.Result r = tools.run(tool, JsonParser.parseString("{" + args + "}").getAsJsonObject());
            CreatePilot.LOGGER.info("[test] {} -> {}", tool, r.text().substring(0, Math.min(700, r.text().length())));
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
        PilotService service = CreatePilot.service();
        AgentTask task = service.newTask(h.getLevel(), o, Direction.SOUTH, false, m -> { });
        CompletableFuture<Void> f = new CompletableFuture<>();
        Thread.ofPlatform().daemon().start(() -> {
            try { script.run(new Session(service, task, service.runner(task), o)); f.complete(null); }
            catch (Throwable e) { CreatePilot.LOGGER.error("[test] failed", e); f.completeExceptionally(e); }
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
            for (String bad : new String[]{"nosuchmod:thing", "minecraft:command_block", "minecraft:oak_stairs[facing=sideways]"}) s.error("place_blocks_batch", "blocks:[{block:'" + bad + at);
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
            CreatePilot.LOGGER.info("[test] mods {}", mods);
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
            CreatePilot.LOGGER.info("[test] described {} blocks, {} refused", ids.size(), refused);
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
                {"claude \"Build a \\\"big\\\" house, with 3 rooms!\"", "not set up"}, {"claude inspect \"what is this?\"", "not set up"}, {"claude build a house", "[Claude]"}, {"claude \"open", "[Claude]"}};
        for (String[] c : cases) {
            replies.clear();
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSource(out).withLevel(h.getLevel()), c[0]);
            CreatePilot.LOGGER.info("[test] /{} -> {}", c[0], replies);
            check(!replies.isEmpty() && replies.getFirst().toLowerCase().contains(c[1].toLowerCase()), c[0] + " -> " + replies);
        }
        replies.clear();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSource(out).withPermission(0), "claude status");
        check(replies.stream().noneMatch(r -> r.contains("Provider")), "players without permission must be refused");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "i")
    public static void vibecodedSetIsOverpowered(GameTestHelper h) {
        var p = h.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        var hit = h.getLevel().damageSources().generic();
        var slots = net.minecraft.world.entity.EquipmentSlot.values();
        var set = java.util.Map.of("HEAD", VibecodedGear.HELMET.toStack(), "CHEST", VibecodedGear.CHESTPLATE.toStack(), "LEGS", VibecodedGear.LEGGINGS.toStack(), "FEET", VibecodedGear.BOOTS.toStack());
        for (var slot : slots) if (set.containsKey(slot.name())) p.setItemSlot(slot, set.get(slot.name()));
        VibecodedGear.tick(p);
        check(p.mayFly() && p.getMaxHealth() == 100, "flight and 100 health");
        p.tickCount = 20;
        VibecodedGear.tick(p);
        p.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        int swing = 0;
        while (p.swinging && swing < 50) { p.aiStep(); swing++; }
        CreatePilot.LOGGER.info("[test] arm swing lasts {} ticks", swing);
        check(p.hasEffect(net.minecraft.world.effect.MobEffects.NIGHT_VISION) && swing >= 6, "the arm swing must stay visible, lasted " + swing);
        check(!p.hurt(hit, 1000) && p.isAlive(), "nothing may hurt the wearer");
        p.kill();
        p.hurt(h.getLevel().damageSources().fellOutOfWorld(), Float.MAX_VALUE);
        p.die(hit);
        VibecodedGear.smite(h.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL), p);
        check(p.isAlive() && p.getHealth() > 0, "not even /kill, the void or the sword");
        p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, net.minecraft.world.item.ItemStack.EMPTY);
        VibecodedGear.tick(p);
        check(!p.mayFly() && p.getMaxHealth() == 20, "the bonus must end with the set");
        for (var type : java.util.List.of(net.minecraft.world.entity.EntityType.WARDEN, net.minecraft.world.entity.EntityType.WITHER, net.minecraft.world.entity.EntityType.IRON_GOLEM)) {
            var mob = h.spawn(type, 5, 2, 5);
            if (mob instanceof net.minecraft.world.entity.boss.wither.WitherBoss w) w.setInvulnerableTicks(200); // still charging up: immune to normal hits
            check(VibecodedGear.SWORD.get().onLeftClickEntity(VibecodedGear.SWORD.toStack(), p, mob) && mob.isDeadOrDying(), "one hit must kill " + type);
            mob.discard();
        }
        h.succeed();
    }

    /** A real AI request. Off by default because it uses the developer's own plan: ./gradlew runGameTestServer -Plive */
    @GameTest(template = "empty", timeoutTicks = Integer.MAX_VALUE / 2, batch = "live")
    public static void livePlatform(GameTestHelper h) {
        if (!Boolean.getBoolean("createpilot.live")) { h.succeed(); return; }
        run(h, s -> {
            var backend = new dev.createpilot.ai.ClaudeCodeBackend();
            String prompt = "Build a 5 by 5 platform of minecraft:stone, one block thick, with its lowest corner at " + s.p(2, 3, 2) + ". Nothing else.";
            String answer = backend.run(new dev.createpilot.ai.AiBackend.Request(s.service.systemPrompt(s.task), prompt, s.service.config.model, "low", 25), s.tools, s.task::isCancelled);
            CreatePilot.LOGGER.info("[test] live answer: {}", answer);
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
