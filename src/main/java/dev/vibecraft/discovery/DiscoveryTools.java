package dev.vibecraft.discovery;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.vibecraft.agent.AgentTask;
import dev.vibecraft.integration.ModIntegration;
import dev.vibecraft.tool.Json;
import dev.vibecraft.tool.Schema;
import dev.vibecraft.tool.ToolException;
import dev.vibecraft.action.ActionRegistry;
import dev.vibecraft.world.Builder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/** Answers "what can I build with?" from the running game's own mod list and registries. Nothing here is hardcoded. */
public final class DiscoveryTools {
    private DiscoveryTools() {}

    public record InstalledMod(String id, String name, String version, boolean createAddon, int blocks, List<String> requires) {}

    public static List<InstalledMod> mods() {
        List<InstalledMod> out = new ArrayList<>();
        for (IModInfo m : ModList.get().getMods()) {
            List<String> requires = m.getDependencies().stream().filter(d -> d.getType() == IModInfo.DependencyType.REQUIRED).map(IModInfo.ModVersion::getModId)
                    .filter(id -> !id.equals("minecraft") && !id.equals("neoforge")).toList();
            int blocks = (int) BuiltInRegistries.BLOCK.keySet().stream().filter(k -> k.getNamespace().equals(m.getModId())).count();
            out.add(new InstalledMod(m.getModId(), m.getDisplayName(), m.getVersion().toString(), !m.getModId().equals("create") && dependsOnCreate(m, 0), blocks, requires));
        }
        return out;
    }

    private static boolean dependsOnCreate(IModInfo m, int depth) {
        if (depth > 6) return false;
        for (var d : m.getDependencies()) {
            if (d.getType() != IModInfo.DependencyType.REQUIRED) continue;
            if (d.getModId().equals("create")) return true;
            var next = ModList.get().getModContainerById(d.getModId());
            if (next.isPresent() && dependsOnCreate(next.get().getModInfo(), depth + 1)) return true;
        }
        return false;
    }

    public static void register(ActionRegistry actions, List<ModIntegration> integrations) {
        ActionRegistry.Group tools = actions.in("discovery", dev.vibecraft.action.Permission.READ);
        tools.add("get_available_mods", "All installed mods with block counts, and which are Create addons. A mod that is not listed is not installed: never plan with it.", Schema.object(), (t, a) -> {
            JsonArray list = new JsonArray();
            for (InstalledMod m : mods()) if (m.blocks > 0 || m.createAddon)
                list.add(Json.object("id", m.id, "name", m.name, "version", m.version, "create_addon", m.createAddon, "blocks", m.blocks, "requires", m.requires.isEmpty() ? null : Json.strings(m.requires)));
            return list;
        });
        tools.add("search_blocks", "Finds placeable blocks by words in their id or name, e.g. query 'propeller' or mod 'createdeco'. All words must match; an empty query lists the mod.",
                Schema.object().opt("query", Schema.string(), "").opt("mod", Schema.string(), "Mod id").opt("offset", Schema.integer(0, 100000), ""), (t, a) -> {
                    String[] words = Json.str(a, "query", "").toLowerCase(Locale.ROOT).replace('_', ' ').trim().split("\\s+");
                    String mod = Json.str(a, "mod", "");
                    List<String> hits = new ArrayList<>();
                    for (var e : BuiltInRegistries.BLOCK.entrySet()) {
                        ResourceLocation id = e.getKey().location();
                        if (!mod.isEmpty() && !id.getNamespace().equals(mod)) continue;
                        String text = (id + " " + e.getValue().getName().getString()).toLowerCase(Locale.ROOT).replace('_', ' ');
                        if (java.util.Arrays.stream(words).allMatch(text::contains)) hits.add(id.toString());
                    }
                    hits.sort(null);
                    int from = Math.min(Json.num(a, "offset", 0), hits.size());
                    return Json.object("total", hits.size(), "blocks", Json.strings(hits.subList(from, Math.min(from + 150, hits.size()))));
                });
        tools.add("get_block_details", "Everything known about up to 20 blocks: state properties and allowed values, defaults, role, in-game description, tags, rotation, stress, mass and lift.",
                Schema.object().req("blocks", Schema.array(Schema.string(), 20), "Ids, optionally with [properties]"), (t, a) -> t.onServer(() -> {
                    JsonArray list = new JsonArray();
                    a.getAsJsonArray("blocks").forEach(e -> {
                        try { list.add(describe(t, e.getAsString(), integrations)); }
                        catch (ToolException ex) { list.add(Json.object("block", e.getAsString(), "error", ex.getMessage())); }
                    });
                    return list;
                }));
        tools.add("get_available_recipes", "Recipes in this game that make or use an item, from every mod, including Create processing recipes.",
                Schema.object().req("item", Schema.string(), "Item id").req("role", Schema.oneOf("output", "input"), ""), DiscoveryTools::recipes);
    }

    private static JsonObject describe(AgentTask t, String text, List<ModIntegration> integrations) {
        BlockState s = Builder.parse(text);
        Block b = s.getBlock();
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(b);
        JsonObject props = new JsonObject();
        for (var p : s.getProperties()) props.addProperty(p.getName(), Builder.value(s, p) + " of " + p.getPossibleValues().stream().map(v -> valueName(p, v)).toList());
        Set<String> roles = new TreeSet<>();
        JsonObject o = Json.object("block", Builder.name(s), "name", b.getName().getString(), "properties", props);
        if (b instanceof EntityBlock) roles.add("functional");
        if (s.isSignalSource() || s.hasAnalogOutputSignal()) roles.add("redstone");
        if (b instanceof FallingBlock) roles.add("falls without support");
        for (ModIntegration i : integrations) i.describe(s, o, roles);
        if (roles.isEmpty()) roles.add("decorative or structural");
        o.add("roles", Json.strings(roles));
        o.addProperty("full_cube", s.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
        o.addProperty("class", b.getClass().getSimpleName());
        o.add("tags", Json.strings(s.getTags().map(k -> k.location().toString()).limit(15).toList()));
        // Create-style mods keep their explanations in translations next to the block name.
        JsonArray help = new JsonArray();
        String base = b.getDescriptionId() + ".tooltip";
        for (String k : List.of("", ".summary", ".condition1", ".behaviour1", ".condition2", ".behaviour2", ".condition3", ".behaviour3"))
            if (Language.getInstance().has(base + k) && !k.isEmpty()) help.add(Language.getInstance().getOrDefault(base + k).replace("_", ""));
        if (!help.isEmpty()) o.add("description", help);
        o.addProperty("mod", id.getNamespace());
        return o;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static String valueName(net.minecraft.world.level.block.state.properties.Property p, Comparable v) { return p.getName(v); }

    private static JsonObject recipes(AgentTask t, JsonObject a) throws InterruptedException {
        ResourceLocation id = ResourceLocation.tryParse(a.get("item").getAsString());
        var item = id == null ? null : BuiltInRegistries.ITEM.getOptional(id).orElse(null);
        if (item == null) throw new ToolException("There is no item " + a.get("item"));
        boolean output = a.get("role").getAsString().equals("output");
        return t.onServer(() -> {
            JsonArray list = new JsonArray();
            int total = 0;
            for (RecipeHolder<?> h : t.level.getRecipeManager().getRecipes()) {
                var result = h.value().getResultItem(t.level.registryAccess());
                boolean match = output ? result.is(item) : h.value().getIngredients().stream().anyMatch(i -> i.test(item.getDefaultInstance()));
                if (!match || ++total > 25) continue;
                List<String> in = h.value().getIngredients().stream().filter(i -> !i.isEmpty()).map(i -> BuiltInRegistries.ITEM.getKey(i.getItems()[0].getItem()).toString()).toList();
                list.add(Json.object("recipe", h.id(), "type", BuiltInRegistries.RECIPE_TYPE.getKey(h.value().getType()), "inputs", Json.strings(in),
                        "output", BuiltInRegistries.ITEM.getKey(result.getItem()) + " x" + result.getCount()));
            }
            return Json.object("total", total, "recipes", list);
        });
    }
}
