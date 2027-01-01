package dev.vibecraft.game;

import com.google.gson.JsonObject;
import dev.vibecraft.action.Action.Trait;
import dev.vibecraft.action.ActionRegistry;
import dev.vibecraft.action.Permission;
import dev.vibecraft.agent.AgentTask;
import dev.vibecraft.tool.Json;
import dev.vibecraft.tool.Schema;
import dev.vibecraft.tool.ToolException;
import dev.vibecraft.world.Builder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Arrays;
import java.util.List;

/** Players: attributes, effects, abilities, items and places. Looking is get_player_status. */
public final class PlayerActions {
    private static final String[] SLOTS = Arrays.stream(EquipmentSlot.values()).filter(s -> s != EquipmentSlot.BODY).map(EquipmentSlot::getName).toArray(String[]::new);

    private static final int MAX_MESSAGE = 1000;
    /** How many blocks a teleported player may drop to the ground. */
    private static final int MAX_FALL = 24;

    private PlayerActions() {}

    public static void register(ActionRegistry actions) {
        String who = "Name; omit for the player you talk to";
        actions.in("player", Permission.READ).add("get_player_attributes", "Base and current values of all attributes of a player, their abilities and effects.",
                Schema.object().opt("player", Schema.string(), who), (t, a) -> t.onServer(() -> state(Targets.player(t, a)))).returns("{player, attributes, abilities, effects}");
        ActionRegistry.Group players = actions.in("player", Permission.PLAYERS);
        players.add("modify_player", "Changes a player: health, food, experience, attributes, effects, abilities and game mode. Only what you give is changed. While the player wears Vibe Armor, it decides about flight and health itself.",
                Schema.object().opt("player", Schema.string(), who)
                        .opt("health", Schema.number(1, 1024), "")
                        .opt("food", Schema.integer(0, 20), "")
                        .opt("xp_levels", Schema.integer(0, 100_000), "New level")
                        .opt("attributes", Targets.attributes(), "")
                        .opt("effects", Targets.effects(), "")
                        .opt("may_fly", Schema.bool(), "")
                        .opt("invulnerable", Schema.bool(), "")
                        .opt("walk_speed", Schema.number(0, 1), "Normal is 0.1")
                        .opt("fly_speed", Schema.number(0, 1), "Normal is 0.05")
                        .opt("game_mode", Schema.oneOf("survival", "creative", "adventure", "spectator"), "Sets may_fly and invulnerable, too"),
                (t, a) -> t.onServer(() -> modify(t, a))).returns("the player's attributes, abilities and effects afterwards");
        players.add("give_items", "Puts items into a player's inventory; what does not fit drops at their feet. For enchantments or other item data use run_commands with give.",
                Schema.object().opt("player", Schema.string(), who)
                        .req("items", Schema.array(Schema.object().req("id", Schema.string(), "").opt("count", Schema.integer(1, 2304), "").build(), 36), ""),
                (t, a) -> t.onServer(() -> give(t, a)));
        players.add("set_player_slot", "Sets or empties one slot of a player: worn equipment, a hand, or the inventory. What was there is lost and returned as text.",
                Schema.object().opt("player", Schema.string(), who)
                        .opt("equipment", Schema.oneOf(SLOTS), "Either this")
                        .opt("inventory", Schema.integer(0, 35), "or this; 0 to 8 is the hotbar")
                        .req("id", Schema.string(), "Item, or minecraft:air to empty the slot")
                        .opt("count", Schema.integer(1, 99), ""),
                (t, a) -> t.onServer(() -> setSlot(t, a)), Trait.DESTRUCTIVE);
        players.add("teleport_player", "Moves a player to a position, also in another dimension. Refuses to put them inside blocks or over the void unless 'unsafe' is set.",
                Schema.object().opt("player", Schema.string(), who)
                        .req("to", Schema.pos(), "Where their feet will be")
                        .opt("dimension", Schema.string(), "e.g. minecraft:the_nether")
                        .opt("unsafe", Schema.bool(), ""),
                (t, a) -> t.onServer(() -> teleport(t, a)));
        players.add("send_message", "Shows a text to a player or everyone: in the chat, above the hotbar, or as a large title.",
                Schema.object().req("text", Schema.string(), "")
                        .opt("player", Schema.string(), "Name; omit for everyone")
                        .opt("style", Schema.oneOf("chat", "actionbar", "title"), "Default chat"),
                (t, a) -> t.onServer(() -> send(t, a)));
    }

    private static JsonObject give(AgentTask t, JsonObject a) {
        ServerPlayer p = Targets.player(t, a);
        List<ItemStack> stacks = a.getAsJsonArray("items").asList().stream().map(e -> item(e.getAsJsonObject())).toList(); // all or nothing
        for (ItemStack s : stacks) while (!s.isEmpty()) {
            ItemStack part = s.split(s.getMaxStackSize());
            if (!p.getInventory().add(part)) p.drop(part, false);
        }
        return Json.object("given", stacks.size(), "player", p.getGameProfile().getName());
    }

    private static JsonObject setSlot(AgentTask t, JsonObject a) {
        ServerPlayer p = Targets.player(t, a);
        if (a.has("equipment") == a.has("inventory")) throw new ToolException("bad_input", "Give either equipment or inventory.");
        ItemStack s = a.get("id").getAsString().matches("(minecraft:)?air") ? ItemStack.EMPTY : item(a), before;
        if (s.getCount() > s.getMaxStackSize()) throw new ToolException("bad_input", "At most " + s.getMaxStackSize() + " fit in one slot.");
        if (a.has("equipment")) {
            EquipmentSlot slot = EquipmentSlot.byName(a.get("equipment").getAsString());
            before = p.getItemBySlot(slot).copy();
            p.setItemSlot(slot, s);
        } else {
            int slot = a.get("inventory").getAsInt();
            before = p.getInventory().getItem(slot).copy();
            p.getInventory().setItem(slot, s);
        }
        return Json.object("ok", true, "replaced", before.isEmpty() ? null : before.getCount() + " " + BuiltInRegistries.ITEM.getKey(before.getItem()));
    }

    private static JsonObject send(AgentTask t, JsonObject a) {
        String text = a.get("text").getAsString();
        if (text.length() > MAX_MESSAGE) throw new ToolException("bad_input", "At most " + MAX_MESSAGE + " characters.");
        Component message = Component.literal(text);
        List<ServerPlayer> to = a.has("player") ? List.of(Targets.player(t, a)) : t.level.getServer().getPlayerList().getPlayers();
        for (ServerPlayer p : to) switch (Json.str(a, "style", "chat")) {
            case "title" -> p.connection.send(new ClientboundSetTitleTextPacket(message));
            case "actionbar" -> p.displayClientMessage(message, true);
            default -> p.sendSystemMessage(message);
        }
        return Json.object("sent_to", to.size());
    }

    static ItemStack item(JsonObject o) {
        ResourceLocation id = ResourceLocation.tryParse(o.get("id").getAsString());
        Item item = id == null ? null : BuiltInRegistries.ITEM.getOptional(id).orElse(null);
        if (item == null || item == Items.AIR) throw new ToolException("bad_input", "There is no item " + o.get("id") + " in this game. Use search_registry.");
        return new ItemStack(item, Json.num(o, "count", 1));
    }

    private static JsonObject state(ServerPlayer p) {
        Abilities b = p.getAbilities();
        return Json.object("player", p.getGameProfile().getName(), "health", p.getHealth(), "game_mode", p.gameMode.getGameModeForPlayer().getName(), "attributes", Targets.attributes(p),
                "abilities", Json.object("may_fly", p.mayFly(), "flying", b.flying, "invulnerable", b.invulnerable, "walk_speed", b.getWalkingSpeed(), "fly_speed", b.getFlyingSpeed()), "effects", Targets.effects(p));
    }

    private static JsonObject modify(AgentTask t, JsonObject a) {
        ServerPlayer p = Targets.player(t, a);
        if (a.has("game_mode")) p.setGameMode(GameType.byName(a.get("game_mode").getAsString()));
        Targets.apply(t, p, a);
        if (a.has("food")) p.getFoodData().setFoodLevel(a.get("food").getAsInt());
        if (a.has("xp_levels")) p.setExperienceLevels(a.get("xp_levels").getAsInt());
        Abilities b = p.getAbilities();
        if (a.has("may_fly")) {
            b.mayfly = Json.flag(a, "may_fly");
            b.flying &= b.mayfly;
        }
        if (a.has("invulnerable")) b.invulnerable = Json.flag(a, "invulnerable");
        if (a.has("walk_speed")) b.setWalkingSpeed(a.get("walk_speed").getAsFloat());
        if (a.has("fly_speed")) b.setFlyingSpeed(a.get("fly_speed").getAsFloat());
        p.onUpdateAbilities();
        return state(p);
    }

    private static JsonObject teleport(AgentTask t, JsonObject a) {
        ServerPlayer p = Targets.player(t, a);
        ResourceLocation id = a.has("dimension") ? ResourceLocation.tryParse(a.get("dimension").getAsString()) : p.level().dimension().location();
        ServerLevel level = id == null ? null : t.level.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, id));
        if (level == null) throw new ToolException("bad_input", "There is no dimension " + a.get("dimension") + ".");
        BlockPos to = Json.pos(a, "to");
        if (!level.isInWorldBounds(to) || !level.getWorldBorder().isWithinBounds(to)) throw new ToolException("bad_input", "That is outside the world.");
        if (!Json.flag(a, "unsafe")) checkSafe(level, to, p.mayFly());
        p.teleportTo(level, to.getX() + 0.5, to.getY(), to.getZ() + 0.5, p.getYRot(), p.getXRot());
        if (p == t.player() && level == t.level) t.origin = to;
        return Json.object("player", p.getGameProfile().getName(), "at", to, "dimension", level.dimension().location(),
                "note", level == t.level ? null : "Building and inspecting still happen in " + t.level.dimension().location() + " until the next request.");
    }

    private static void checkSafe(ServerLevel level, BlockPos to, boolean flies) {
        for (BlockPos q : List.of(to, to.above())) {
            BlockState s = level.getBlockState(q);
            if (!s.getCollisionShape(level, q).isEmpty() || !s.getFluidState().isEmpty()) throw new ToolException("There is " + Builder.name(s) + " at " + q.toShortString() + ". Choose another place.");
        }
        if (flies) return;
        for (int i = 1; i <= MAX_FALL; i++) if (!level.getBlockState(to.below(i)).isAir()) return;
        throw new ToolException("There is no ground within " + MAX_FALL + " blocks below. Choose another place.");
    }
}
