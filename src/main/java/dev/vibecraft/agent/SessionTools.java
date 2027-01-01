package dev.vibecraft.agent;

import com.google.gson.JsonObject;
import dev.vibecraft.action.Action.Trait;
import dev.vibecraft.action.ActionRegistry;
import dev.vibecraft.action.Permission;
import dev.vibecraft.config.PilotConfig;
import dev.vibecraft.skills.SkillRegistry;
import dev.vibecraft.tool.Json;
import dev.vibecraft.tool.Schema;
import dev.vibecraft.tool.ToolException;
import net.minecraft.core.BlockPos;

/** Tools about the request itself: guides, the plan, and talking to the player. */
final class SessionTools {
    private static final int MAX_LIST = 30;

    private SessionTools() {}

    static void register(ActionRegistry actions, SkillRegistry skills, PilotConfig config) {
        ActionRegistry.Group tools = actions.in("session", Permission.READ);
        tools.add("load_skill", "Loads a building guide with verified mechanics. Load every guide that fits before planning.",
                Schema.object().req("id", Schema.string(), ""), (t, a) -> loadSkill(skills, a.get("id").getAsString()));
        tools.add("submit_plan", "Records your construction plan and loads the whole site, even beyond the player's view. Required before the first block is placed.",
                Schema.object().req("type", Schema.string(), "")
                        .req("description", Schema.string(), "One sentence for the player")
                        .req("from", Schema.pos(), "Site corner")
                        .req("to", Schema.pos(), "Opposite corner")
                        .req("stages", Schema.array(Schema.string(), MAX_LIST), "")
                        .req("verification", Schema.array(Schema.string(), MAX_LIST), "What you will check at the end"),
                SessionTools::submitPlan, Trait.CONVERSATION);
        tools.add("report_progress", "Tells the player which stage is starting. One short sentence, only at stage changes.",
                Schema.object().req("message", Schema.string(), ""), (t, a) -> {
                    t.stage = a.get("message").getAsString();
                    if (config.progressMessages) t.say(t.stage);
                    return Json.object("ok", true);
                }, Trait.CONVERSATION);
        tools.add("ask_player", "Asks one short question and waits for the answer. Only when a sensible default is impossible.",
                Schema.object().req("question", Schema.string(), ""), (t, a) -> {
                    String answer = t.ask(a.get("question").getAsString() + "  (answer with /vibe \"...\")");
                    return Json.object("answer", answer == null ? "No answer. Decide yourself." : answer);
                }, Trait.CONVERSATION, Trait.NO_TIMEOUT);
    }

    private static JsonObject loadSkill(SkillRegistry skills, String id) {
        SkillRegistry.Skill s = skills.get(id);
        if (s == null) throw new ToolException("No such skill. Available: " + skills.all().stream().map(SkillRegistry.Skill::id).toList());
        return Json.object("id", s.id(), "version", s.version(), "guide", s.body());
    }

    private static JsonObject submitPlan(AgentTask t, JsonObject a) throws InterruptedException {
        BlockPos from = Json.pos(a, "from"), to = Json.pos(a, "to");
        t.loadSite(from, to);
        t.planned = true;
        t.siteMin = BlockPos.min(from, to);
        t.siteMax = BlockPos.max(from, to);
        t.say("Plan: " + a.get("description").getAsString());
        return Json.object("accepted", true);
    }
}
