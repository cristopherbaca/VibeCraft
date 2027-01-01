package dev.vibecraft.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.vibecraft.agent.AgentTask;
import dev.vibecraft.agent.PilotService;
import dev.vibecraft.mcp.McpServer;
import dev.vibecraft.mod.VibeCraft;
import dev.vibecraft.tool.Json;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** The action runtime in a real server, driven over the real MCP server the way Claude Code drives it. */
@GameTestHolder(VibeCraft.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RuntimeGameTests {
    private interface Script { void run(Client c) throws Exception; }

    /** An MCP client. */
    private record Client(PilotService service, AgentTask task, McpServer mcp, HttpClient http, BlockPos o) {
        HttpResponse<String> post(String body) throws Exception {
            return http.send(HttpRequest.newBuilder(URI.create(mcp.url())).header("Authorization", "Bearer " + mcp.token()).POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        }

        JsonObject rpc(String method, JsonObject params) throws Exception { return JsonParser.parseString(post(Json.object("jsonrpc", "2.0", "id", 1, "method", method, "params", params).toString()).body()).getAsJsonObject(); }

        private JsonObject call(String action, JsonObject args) throws Exception {
            JsonObject r = rpc("tools/call", Json.object("name", action, "arguments", args)).getAsJsonObject("result");
            String text = r.getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString();
            VibeCraft.LOGGER.info("[test] {} -> {}", action, text.substring(0, Math.min(400, text.length())));
            return Json.object("error", r.get("isError"), "data", JsonParser.parseString(text));
        }

        JsonElement ok(String action, Object... args) throws Exception {
            JsonObject r = call(action, Json.object(args));
            check(!r.get("error").getAsBoolean(), action + ": " + r);
            return r.get("data");
        }

        /** @return the message, after checking the code */
        String fails(String code, String action, Object... args) throws Exception {
            JsonObject r = call(action, Json.object(args));
            check(r.get("error").getAsBoolean(), action + " should have failed: " + r);
            JsonObject e = r.getAsJsonObject("data").getAsJsonObject("error");
            check(e.get("code").getAsString().equals(code), action + " should fail with " + code + ": " + e);
            return e.get("message").getAsString();
        }

        <T> T server(Supplier<T> s) throws Exception { return task.level.getServer().submit(s).get(); }

        void script(String id, String permissions, String source) throws Exception {
            ok("write_script", "id", id, "description", "test", "permissions", JsonParser.parseString(permissions), "source", source);
        }

        void waitFor(String what, Supplier<Boolean> s) throws Exception {
            for (int i = 0; i < 200; i++) { if (server(s)) return; Thread.sleep(50); }
            throw new AssertionError("Waited in vain for " + what);
        }
    }

    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

    private static void run(GameTestHelper h, Script script) {
        PilotService service = VibeCraft.service();
        try { service.setAiControl(true); } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
        BlockPos o = h.absolutePos(new BlockPos(0, 1, 0));
        AgentTask task = service.newTask(h.getLevel(), o, Direction.SOUTH, false, m -> VibeCraft.LOGGER.info("[test] said: {}", m));
        CompletableFuture<Void> f = new CompletableFuture<>();
        Thread.ofPlatform().daemon().start(() -> {
            try (McpServer mcp = new McpServer(service.runner(task)); HttpClient http = HttpClient.newHttpClient()) { script.run(new Client(service, task, mcp, http, o)); f.complete(null); }
            catch (Throwable e) { VibeCraft.LOGGER.error("[test] failed", e); f.completeExceptionally(e); }
        });
        h.succeedWhen(() -> {
            if (f.isCompletedExceptionally()) h.runAfterDelay(1, () -> h.fail(String.valueOf(f.exceptionNow().getMessage())));
            h.assertTrue(f.isDone() && !f.isCompletedExceptionally(), "not finished");
        });
    }

    private static void answer(AgentTask t, String text) {
        Thread.ofPlatform().daemon().start(() -> { try { while (!t.answer(text)) Thread.sleep(20); } catch (InterruptedException ignored) { } });
    }

    @GameTest(template = "empty", timeoutTicks = 2_000_000, batch = "runtime1")
    public static void actionsAreDiscovered(GameTestHelper h) {
        run(h, c -> {
            JsonArray tools = c.rpc("tools/list", new JsonObject()).getAsJsonObject("result").getAsJsonArray("tools");
            check(tools.size() == c.service.engine.actions.all().size(), "every action must be listed: " + tools.size());
            for (var e : tools) {
                JsonObject t = e.getAsJsonObject();
                check(t.getAsJsonObject("inputSchema").get("type").getAsString().equals("object") && !t.get("description").getAsString().isBlank() && t.getAsJsonObject("annotations").has("readOnlyHint"), "incomplete: " + t);
            }
            VibeCraft.LOGGER.info("[test] {} tools", tools.size());
            check(c.ok("list_actions").getAsJsonObject().keySet().containsAll(java.util.List.of("world", "player", "entity", "environment", "automation", "mechanics", "script", "client", "session")), "all modules");
            check(c.ok("list_actions", "name", "spawn_entities").toString().contains("\"permission\":\"entities\""), "details of one");
            c.service.config.permissions.put("entities", "deny");
            try {
                check(!c.service.runner(c.task).definitions().toString().contains("\"spawn_entities\""), "denied actions must not be offered");
                c.fails("permission_denied", "spawn_entities", "type", "minecraft:cow", "at", c.o);
            } finally { c.service.config.permissions.remove("entities"); }
        });
    }

    @GameTest(template = "empty", timeoutTicks = 2_000_000, batch = "runtime2", skyAccess = true)
    public static void inspectBuildPreviewUndo(GameTestHelper h) {
        run(h, c -> {
            check(c.ok("get_player_context").getAsJsonObject().get("position").toString().equals(Json.pos(c.o).toString()), "where am I");
            check(c.ok("get_environment").getAsJsonObject().getAsJsonObject("game_rules").has("doDaylightCycle"), "game rules");
            c.ok("survey_terrain", "center", c.o.offset(8, 0, 8), "radius", 4);
            JsonObject walls = Json.object("from", c.o.offset(2, 1, 2), "to", c.o.offset(6, 4, 6), "block", "minecraft:oak_planks", "mode", "walls");
            JsonObject preview = c.ok("preview_action", "action", "fill_region", "args", walls).getAsJsonObject();
            check(preview.get("would_change").getAsInt() == 64 && c.server(() -> c.task.level.getBlockState(c.o.offset(2, 1, 2)).isAir()), "a preview must count and change nothing: " + preview);
            JsonArray steps = new JsonArray();
            steps.add(Json.object("action", "fill_region", "args", Json.object("from", c.o.offset(2, 0, 2), "to", c.o.offset(6, 0, 6), "block", "minecraft:stone")));
            steps.add(Json.object("action", "fill_region", "args", walls));
            steps.add(Json.object("action", "remove_blocks", "args", Json.object("from", c.o.offset(4, 1, 2), "to", c.o.offset(4, 2, 2))));
            c.task.planned = true;
            check(c.ok("run_actions", "steps", steps).getAsJsonObject().get("done").getAsInt() == 3, "three steps");
            check(c.server(() -> c.task.level.getBlockState(c.o.offset(2, 4, 2)).is(Blocks.OAK_PLANKS) && c.task.level.getBlockState(c.o.offset(4, 0, 4)).is(Blocks.STONE) && c.task.level.getBlockState(c.o.offset(4, 1, 2)).isAir()), "walls, floor and door must be in the world");
            c.ok("place_blocks_batch", "blocks", JsonParser.parseString("[{block:'minecraft:redstone_lamp',at:[" + Json.pos(c.o.offset(9, 1, 9)) + "]}]"));
            c.ok("set_block_properties", "at", JsonParser.parseString("[" + Json.pos(c.o.offset(9, 1, 9)) + "]"), "properties", Json.object("lit", "true"));
            c.fails("bad_input", "set_block_properties", "at", JsonParser.parseString("[" + Json.pos(c.o.offset(9, 1, 9)) + "]"), "properties", Json.object("facing", "up"));
            c.ok("fill_region", "from", c.o.offset(14, 0, 14), "to", c.o.offset(30, 2, 30), "block", "minecraft:dirt");
            c.ok("shape_terrain", "center", c.o.offset(22, 0, 22), "radius", 6, "mode", "raise", "amount", 5);
            check(c.server(() -> c.task.level.getBlockState(c.o.offset(22, 7, 22)).is(Blocks.DIRT)), "a hill of 5");
            c.service.finish(c.task);
            CompletableFuture<Void> done = new CompletableFuture<>();
            c.server(() -> { try { return c.service.undo(result -> done.complete(null)); } catch (Exception e) { throw new IllegalStateException(e); } });
            done.get();
            check(c.server(() -> c.task.level.getBlockState(c.o.offset(2, 4, 2)).isAir() && c.task.level.getBlockState(c.o.offset(22, 7, 22)).isAir()), "undo");
        });
    }

    @GameTest(template = "empty", timeoutTicks = 2_000_000, batch = "runtime3")
    public static void entitiesAndEnvironment(GameTestHelper h) {
        run(h, c -> {
            JsonElement attributes = JsonParser.parseString("[{id:'minecraft:generic.max_health',value:40}]");
            String id = c.ok("spawn_entities", "type", "minecraft:cow", "at", c.o.offset(5, 1, 5), "name", "Berta", "attributes", attributes, "health", 40).getAsJsonObject().getAsJsonArray("spawned").get(0).getAsString();
            Cow cow = c.server(() -> (Cow) c.task.level.getEntity(java.util.UUID.fromString(id)));
            check(cow != null && cow.getMaxHealth() == 40 && cow.getHealth() == 40, "a cow with 40 health");
            c.ok("modify_entity", "uuid", id, "attributes", JsonParser.parseString("[{id:'minecraft:generic.scale',value:2}]"), "glowing", true, "behavior", "stay");
            check(cow.getAttributeValue(Attributes.SCALE) == 2 && cow.hasGlowingTag(), "twice the size, glowing");
            check(c.ok("inspect_entity", "uuid", id).getAsJsonObject().get("behavior").getAsString().equals("stay"), "behavior");
            check(c.fails("failed", "modify_entity", "uuid", id, "behavior", "guard").contains("cannot attack"), "cows cannot guard");
            answer(c.task, "no");
            check(c.fails("failed", "remove_entities", "type", "minecraft:cow", "radius", 32).contains("did not allow") && cow.isAlive(), "named creatures need a yes");
            c.ok("modify_entity", "uuid", id, "name", "");
            check(c.ok("remove_entities", "type", "minecraft:cow", "radius", 32).getAsJsonObject().get("removed").getAsInt() == 1 && cow.isRemoved(), "gone");

            c.ok("set_environment", "time", "midnight", "weather", "thunder", "game_rules", Json.object("randomTickSpeed", 7));
            var level = c.task.level;
            check(c.server(() -> level.getDayTime() % 24000 / 100 == 180 && level.getServer().overworld().isThundering() && level.getGameRules().getInt(net.minecraft.world.level.GameRules.RULE_RANDOMTICKING) == 7), "midnight, thunder, rule");
            c.fails("bad_input", "set_environment", "game_rules", Json.object("randomTickSpeed", "fast"));
            c.fails("bad_input", "set_environment", "game_rules", Json.object("noSuchRule", true));
            c.ok("set_environment", "time", "day", "weather", "clear", "game_rules", Json.object("randomTickSpeed", 3));
            check(c.server(() -> !level.isRaining()), "clear again");
        });
    }

    @GameTest(template = "empty", timeoutTicks = 2_000_000, batch = "runtime4")
    public static void scriptsRunReloadAndStayInside(GameTestHelper h) {
        run(h, c -> {
            c.service.config.confirmScripts = true;
            String mark = "/* " + System.nanoTime() + " */"; // approvals outlive the test world
            try {
                c.script("gt_once", "['build']", mark + "vibe.log('hi'); vibe.call('fill_region', {from: " + Json.pos(c.o.offset(1, 1, 1)) + ", to: " + Json.pos(c.o.offset(3, 1, 3)) + ", block: 'minecraft:gold_block'}); ({sum: [1, 2, 3].reduce((a, b) => a + b)})");
                answer(c.task, "no");
                c.fails("permission_denied", "run_script", "id", "gt_once");
                answer(c.task, "yes");
                JsonObject r = c.ok("run_script", "id", "gt_once").getAsJsonObject();
                check(r.getAsJsonObject("result").get("sum").getAsInt() == 6 && r.getAsJsonArray("log").size() == 1 && !r.get("keeps_running").getAsBoolean(), "result and log: " + r);
                check(c.server(() -> c.task.level.getBlockState(c.o.offset(2, 1, 2)).is(Blocks.GOLD_BLOCK)), "the script must have built");
                c.service.config.confirmScripts = false;

                // Reacts to an event, keeps numbers, adds an action; the reload replaces all of it.
                String behavior = mark + "vibe.on('entity_spawn', {entity: 'minecraft:pig'}, e => { vibe.store.set('pigs', vibe.store.get('pigs', 0) + 1); vibe.call('modify_entity', {uuid: e.uuid, name: 'NAME'}); });"
                        + "vibe.every(5, () => vibe.store.set('ticks', vibe.store.get('ticks', 0) + 1)); vibe.action('gt_double', 'Doubles', {n: 'integer'}, a => a.n * 2);";
                c.script("gt_pigs", "['entities']", behavior.replace("NAME", "One"));
                check(c.ok("run_script", "id", "gt_pigs").getAsJsonObject().get("keeps_running").getAsBoolean(), "keeps running");
                JsonArray use = JsonParser.parseString("[{action:'gt_double',args:{n:21}}]").getAsJsonArray();
                check(c.ok("run_actions", "steps", use).toString().contains("\"result\":42"), "a new action, at once");
                check(c.rpc("tools/list", new JsonObject()).toString().contains("run_script"), "the list stays readable");
                var pig = c.server(() -> { var p = EntityType.PIG.create(c.task.level); p.setPos(c.o.offset(8, 1, 8).getCenter()); c.task.level.addFreshEntity(p); return p; });
                c.waitFor("the name", () -> pig.hasCustomName() && pig.getCustomName().getString().equals("One"));
                c.script("gt_pigs", "['entities']", behavior.replace("NAME", "Two"));
                c.ok("run_script", "id", "gt_pigs");
                var second = c.server(() -> { var p = EntityType.PIG.create(c.task.level); p.setPos(c.o.offset(8, 1, 8).getCenter()); c.task.level.addFreshEntity(p); return p; });
                c.waitFor("the new version", () -> second.hasCustomName() && second.getCustomName().getString().equals("Two"));
                Thread.sleep(500);
                JsonObject stored = c.ok("inspect_script", "id", "gt_pigs").getAsJsonObject().getAsJsonObject("stored");
                check(stored.get("pigs").getAsInt() == 2 && stored.get("ticks").getAsInt() > 0, "one listener after the reload, and its memory is kept: " + stored);
                c.server(() -> { pig.discard(); second.discard(); return null; });
                c.ok("remove_behavior", "id", "gt_pigs");
                check(c.service.engine.actions.find("gt_double") == null, "its action goes with it");

                // Mistakes and attempts to get out.
                check(c.fails("script_error", "write_script", "id", "gt_bad", "description", "x", "permissions", new JsonArray(), "source", "let a = 1;\nlet b = ;").contains("line 2"), "syntax errors name the line");
                String[][] cases = {{"\n\nnope.x()", "line 3"}, {"while (true) {}", "too long"}, {"while (true) { try { while (true) {} } catch (e) {} finally { continue } }", "too long"}, {"function f() { f() } f()", ""}, {"'x'.repeat(1e9)", "too long"},
                        {"java.lang.System.exit(1)", "java"}, {"Packages.java.lang.Runtime", "Packages"}, {"vibe.call('fill_region', {})", "declare"}, {"vibe.call('write_script', {})", "not available"}, {"vibe.on('nothing', () => 1)", "no event"},
                        {"var c = vibe.call.constructor.constructor; c('return java')()", "java"}, {"try { vibe.call('nope') } catch (e) { if (e.javaException || e.rhinoException) 'leak'; else throw e }", "Unknown tool"}};
                c.service.config.scriptStartMs = 300;
                for (String[] x : cases) {
                    c.script("gt_bad", "[]", x[0]);
                    String message = c.fails("script_error", "run_script", "id", "gt_bad");
                    check(message.contains(x[1]), x[0] + " -> " + message);
                }
                c.script("gt_bad", "[]", "[typeof java, typeof Packages, typeof JavaImporter, typeof getClass, typeof load, typeof require, typeof XMLHttpRequest, typeof process].join()");
                check(c.ok("run_script", "id", "gt_bad").getAsJsonObject().get("result").getAsString().replace("undefined", "").equals(",,,,,,,"), "nothing of Java in there");
            } finally {
                c.service.config.scriptStartMs = 5000;
                c.service.config.confirmScripts = true;
                for (String id : new String[]{"gt_once", "gt_pigs", "gt_bad"}) c.service.scripts.remove(id);
            }
        });
    }

    @GameTest(template = "empty", timeoutTicks = 2_000_000, batch = "runtime5")
    public static void automationsAndMechanics(GameTestHelper h) {
        run(h, c -> {
            try {
                JsonElement steps = JsonParser.parseString("[{action:'modify_entity',args:{uuid:'{uuid}',name:'a {entity}'}}]");
                c.ok("create_automation", "id", "gt_auto", "description", "x", "on_event", "entity_spawn", "filter", Json.object("entity", "sheep"), "steps", steps);
                var sheep = c.server(() -> { var p = EntityType.SHEEP.create(c.task.level); p.setPos(c.o.offset(8, 1, 8).getCenter()); c.task.level.addFreshEntity(p); return p; });
                c.waitFor("the name", () -> sheep.hasCustomName() && sheep.getCustomName().getString().equals("a minecraft:sheep"));
                c.ok("create_automation", "id", "gt_later", "description", "x", "after_ticks", 10, "steps", JsonParser.parseString("[{action:'fill_region',args:{from:" + Json.pos(c.o) + ",to:" + Json.pos(c.o) + ",block:'minecraft:sponge'}}]"));
                c.waitFor("the block", () -> c.task.level.getBlockState(c.o).is(Blocks.SPONGE));
                check(!c.ok("list_behaviors").toString().contains("gt_later"), "once means once");
                c.fails("bad_input", "create_automation", "id", "gt_x", "description", "x", "after_ticks", 10, "steps", JsonParser.parseString("[{action:'ask_player'}]"));

                c.ok("set_mechanic", "id", "gt_rule", "description", "x", "mechanic", "damage", "factor", 0, "match", Json.object("entity", "minecraft:sheep"));
                check(!c.server(() -> sheep.hurt(c.task.level.damageSources().generic(), 3)) && sheep.getHealth() == sheep.getMaxHealth(), "sheep cannot be hurt");
                c.ok("set_mechanic", "id", "gt_rule", "description", "x", "mechanic", "damage", "factor", 2, "match", Json.object("entity", "minecraft:sheep"));
                c.server(() -> sheep.hurt(c.task.level.damageSources().generic(), 2));
                check(sheep.getHealth() == sheep.getMaxHealth() - 4, "double damage: " + sheep.getHealth());

                // The main switch stops all of it.
                c.server(() -> { try { c.service.setAiControl(false); } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); } return null; });
                float before = sheep.getHealth();
                c.server(() -> { sheep.invulnerableTime = 0; return sheep.hurt(c.task.level.damageSources().generic(), 1); });
                check(sheep.getHealth() == before - 1, "rules stop, too");
                c.fails("ai_control_off", "get_player_context");
                c.fails("ai_control_off", "fill_region", "from", c.o, "to", c.o, "block", "minecraft:stone");
                check(c.server(() -> c.task.level.getBlockState(c.o).is(Blocks.SPONGE)), "nothing may change");
                c.server(() -> { try { c.service.setAiControl(true); } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); } sheep.discard(); return null; });
                check(c.ok("list_behaviors").toString().contains("gt_rule"), "and come back");
            } finally { for (String id : new String[]{"gt_auto", "gt_later", "gt_rule"}) c.service.automations.remove(id); c.service.config.aiControl = true; }
        });
    }

    @GameTest(template = "empty", timeoutTicks = 2_000_000, batch = "runtime8")
    public static void behaviorsEventsAndEveryMechanic(GameTestHelper h) {
        run(h, c -> {
            var level = c.task.level;
            c.task.planned = true;
            String[] rules = {"healing", "fall_damage", "knockback", "drops", "experience", "natural_spawn"};
            try {
                c.ok("fill_region", "from", c.o.offset(0, -1, 0), "to", c.o.offset(12, -1, 12), "block", "minecraft:stone");
                String zombie = c.ok("spawn_entities", "type", "minecraft:husk", "at", c.o.offset(9, 0, 9), "ai", false, "persistent", true).getAsJsonObject().getAsJsonArray("spawned").get(0).getAsString();
                var victim = c.server(() -> (net.minecraft.world.entity.LivingEntity) level.getEntity(java.util.UUID.fromString(zombie)));
                String wolf = c.ok("spawn_entities", "type", "minecraft:wolf", "at", c.o.offset(4, 0, 4), "behavior", "guard").getAsJsonObject().getAsJsonArray("spawned").get(0).getAsString();
                c.waitFor("the guard to attack", () -> victim.getHealth() < victim.getMaxHealth());
                c.ok("remove_entities", "uuids", JsonParser.parseString("['" + wolf + "']"));

                BlockPos glass = c.o.offset(3, 0, 9);
                c.ok("fill_region", "from", glass, "to", glass, "block", "minecraft:glass");
                c.ok("trigger_world_event", "event", "explosion", "at", glass.above(2), "power", 3);
                check(c.server(() -> level.getBlockState(glass).is(Blocks.GLASS)), "a harmless explosion");
                c.ok("trigger_world_event", "event", "explosion", "at", glass.above(), "power", 3, "break_blocks", true);
                check(c.server(() -> level.getBlockState(glass).isAir()), "a real one");
                c.ok("trigger_world_event", "event", "particles", "at", glass, "id", "minecraft:flame");
                c.ok("trigger_world_event", "event", "sound", "at", glass, "id", "minecraft:block.bell.use");
                c.fails("bad_input", "trigger_world_event", "event", "sound", "at", glass, "id", "no.such");
                c.ok("trigger_world_event", "event", "lightning", "at", glass, "harmless", true);

                for (String r : rules) c.ok("set_mechanic", "id", "gt_" + r, "description", "x", "mechanic", r, "factor", 0);
                c.server(() -> {
                    victim.setHealth(5);
                    victim.heal(5);
                    check(victim.getHealth() == 5, "no healing");
                    victim.causeFallDamage(12, 1, level.damageSources().fall());
                    check(victim.getHealth() == 5, "no fall damage");
                    victim.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
                    victim.knockback(2, 1, 0);
                    check(victim.getDeltaMovement().horizontalDistance() == 0, "no knockback");
                    var fresh = EntityType.HUSK.create(level);
                    net.neoforged.neoforge.event.EventHooks.finalizeMobSpawn(fresh, level, level.getCurrentDifficultyAt(c.o), net.minecraft.world.entity.MobSpawnType.NATURAL, null);
                    check(fresh.isSpawnCancelled(), "no natural spawns");
                    victim.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND));
                    ((net.minecraft.world.entity.Mob) victim).setGuaranteedDrop(net.minecraft.world.entity.EquipmentSlot.MAINHAND);
                    victim.setLastHurtByPlayer(net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level));
                    victim.hurt(level.damageSources().generic(), 100);
                    return null;
                });
                c.waitFor("the end", victim::isRemoved);
                check(c.server(() -> level.getEntitiesOfClass(net.minecraft.world.entity.Entity.class, new net.minecraft.world.phys.AABB(c.o).inflate(20), e -> e instanceof net.minecraft.world.entity.item.ItemEntity i && i.getItem().is(net.minecraft.world.item.Items.DIAMOND) || e instanceof net.minecraft.world.entity.ExperienceOrb).isEmpty()), "neither drops nor experience");
            } finally { for (String r : rules) c.service.automations.remove("gt_" + r); }
        });
    }

    /** Both sides count each other's behaviors, which once could have made them wait for each other forever. */
    @GameTest(template = "empty", timeoutTicks = 2_000_000, batch = "runtime7")
    public static void scriptsAndAutomationsAtOnce(GameTestHelper h) {
        run(h, c -> {
            try {
                java.util.function.BiFunction<String, JsonObject, java.util.concurrent.Callable<Void>> caller = (action, args) -> () -> { // like two programs with a session each
                    AgentTask t = c.service.backgroundTask(c.task.level, c.o, null, dev.vibecraft.runtime.Source.PLAYER, "test");
                    for (int i = 0; i < 1500; i++) { // removed every time, because only new ones are counted
                        var r = c.service.engine.execute(t, action, args);
                        check(r.ok(), r.message());
                        c.service.scripts.remove(action.equals("write_script") ? "gt_race" : "");
                        if (action.equals("set_mechanic")) c.service.automations.remove("gt_race_rule");
                    }
                    return null;
                };
                var scripts = caller.apply("write_script", Json.object("id", "gt_race", "description", "x", "permissions", new JsonArray(), "source", "1"));
                var rules = caller.apply("set_mechanic", Json.object("id", "gt_race_rule", "description", "x", "mechanic", "drops", "factor", 1));
                var pool = java.util.concurrent.Executors.newFixedThreadPool(2, Thread.ofPlatform().daemon().factory());
                var a = pool.submit(scripts);
                var b = pool.submit(rules);
                a.get(60, java.util.concurrent.TimeUnit.SECONDS);
                b.get(60, java.util.concurrent.TimeUnit.SECONDS);
                pool.shutdown();
            } finally { c.service.scripts.remove("gt_race"); c.service.automations.remove("gt_race_rule"); }
        });
    }

    @GameTest(template = "empty", timeoutTicks = 2_000_000, batch = "runtime6")
    public static void errorsAreAnswers(GameTestHelper h) {
        run(h, c -> {
            for (String bad : new String[]{"not json", "[]", "[".repeat(100_000)}) check(c.post(bad).statusCode() == 400, "malformed: " + bad.substring(0, 2));
            check(c.post("{\"id\":1,\"method\":{\"a\":1}}").body().contains("-32602") && c.post("{\"id\":1,\"method\":\"nope\"}").body().contains("-32601"), "wrong types and methods");
            c.fails("unknown_action", "no_such_action");
            check(c.fails("bad_input", "fill_region").contains("required"), "missing arguments");
            check(c.fails("bad_input", "survey_terrain", "center", "here", "radius", 5).contains("array"), "wrong type");
            c.fails("bad_input", "set_mechanic", "id", "x", "description", "x", "mechanic", "damage", "factor", 1e300);
            JsonElement deep = new JsonObject();
            for (int i = 0; i < 100; i++) deep = Json.object("a", deep);
            c.fails("too_large", "run_actions", "steps", deep);
            c.fails("too_large", "load_skill", "id", "x".repeat(3_000_000));
            c.fails("failed", "get_client_view"); // nobody is playing here
            c.fails("failed", "modify_player", "health", 5);
            c.task.planned = true;
            int limit = c.service.config.actionTimeoutSeconds;
            c.service.config.actionTimeoutSeconds = 1;
            // Registered from outside, as another mod would do it.
            c.service.engine.actions.in("gametest", dev.vibecraft.action.Permission.READ).add("gt_slow", "Never ends", dev.vibecraft.tool.Schema.object(), (t, a) -> { while (true) { t.onServer(() -> 1); Thread.sleep(20); } });
            try { c.fails("timeout", "gt_slow"); } finally { c.service.engine.actions.remove("gt_slow"); c.service.config.actionTimeoutSeconds = limit; }
            c.service.config.actions.put("run_commands", "ask");
            try {
                answer(c.task, "no");
                c.fails("permission_denied", "run_commands", "commands", JsonParser.parseString("['time query day']"));
                answer(c.task, "yes");
                c.ok("run_commands", "commands", JsonParser.parseString("['time query day']"));
                c.ok("run_commands", "commands", JsonParser.parseString("['time query day']")); // asked once per request
            } finally { c.service.config.actions.remove("run_commands"); }
            check(c.ok("get_action_history", "only_failures", true, "limit", 50).toString().contains("unknown_action"), "failures are in the log");
        });
    }
}
