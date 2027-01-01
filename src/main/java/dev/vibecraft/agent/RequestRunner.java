package dev.vibecraft.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.vibecraft.action.Action.Trait;
import dev.vibecraft.ai.AiBackend;
import dev.vibecraft.ai.AiException;
import dev.vibecraft.ai.Connection;
import dev.vibecraft.ai.Connections;
import dev.vibecraft.ai.ModelRouter;
import dev.vibecraft.ai.ToolRunner;
import dev.vibecraft.mod.VibeCraft;
import dev.vibecraft.skills.SkillRegistry;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Carries out one request of the player with the AI: which model works, what a second one adds, and who takes over when one fails. Blocks. */
final class RequestRunner {
    private static final int HELPER_TURNS = 60;
    private static final String PLANNER = "\nAnother model will do the building. Do not use tools. Reply with only a construction plan of at most 25 lines: size, layout, materials, stages, and how to check that it works.";
    private static final String REVIEWER = "\nYou only review: look at what another model just built for the player, with the reading tools you have. "
            + "If it is good, reply with only OK. Otherwise list the concrete mistakes that must be fixed, with coordinates, in at most 10 lines.";

    private static final ToolRunner NO_TOOLS = new ToolRunner() {
        @Override public JsonArray definitions() { return new JsonArray(); }
        @Override public Result run(String name, JsonObject input) { return new Result("No tools here.", true); }
    };

    /** Knows whether anything was done, which the next model has to hear about. */
    private record Counted(ToolRunner tools, AtomicInteger calls) implements ToolRunner {
        @Override public JsonArray definitions() { return tools.definitions(); }
        @Override public Result run(String name, JsonObject input) {
            calls.incrementAndGet();
            return tools.run(name, input);
        }
    }

    private final PilotService service;
    private final Connections connections;
    private final SkillRegistry skills;
    private final Conversation conversation = new Conversation();

    RequestRunner(PilotService service, Connections connections, SkillRegistry skills) {
        this.service = service;
        this.connections = connections;
        this.skills = skills;
    }

    /** Throws when no connection may or can take the request. */
    ModelRouter.Route route(AgentTask task, String prompt) throws AiException { return ModelRouter.route(connections, prompt, task.isPrivate); }

    /** @return the answer for the player */
    String run(AgentTask task, String prompt, ModelRouter.Route route) throws AiException, InterruptedException {
        String full = task.markedArea == null ? prompt : prompt + "\n\n(" + task.markedArea + ")";
        Connection helper = helper(task, route);
        String answer = helper == null ? converse(task, full, route) : withHelp(task, full, route, helper);
        conversation.add(prompt, answer, route.isPrivate());
        return answer;
    }

    /** The second model, or null when this request does without one. */
    private Connection helper(AgentTask task, ModelRouter.Route route) {
        if (!connections.teamwork() || route.kind() == ModelRouter.Kind.CHAT || route.isPrivate() || task.readOnly) return null;
        return connections.find(connections.helper());
    }

    /** The helper plans, the model of the route builds, the helper checks, and the builder repairs. */
    private String withHelp(AgentTask task, String prompt, ModelRouter.Route route, Connection helper) throws AiException, InterruptedException {
        String plan = help(task, helper, PLANNER, prompt, NO_TOOLS);
        String answer = converse(task, plan.isBlank() ? prompt : prompt + "\n\nA second model suggests this plan. Use what is good about it:\n" + plan, route);
        if (!task.planned || task.history.isEmpty()) return answer;
        String review = help(task, helper, REVIEWER,
                "The player asked: " + prompt + "\n\nThe site is from " + task.siteMin + " to " + task.siteMax + ". The builder reported: " + answer,
                service.runner(task, a -> a.reads() && !a.is(Trait.CONVERSATION)));
        if (review.isBlank() || review.strip().matches("(?i)ok\\W*")) return answer;
        return converse(task, "You just built this for the player: " + prompt + "\nYour report was: " + answer
                + "\n\nA second model checked it and found problems. Look for yourself, fix what is really wrong, and report to the player as if this were your first report:\n" + review, route);
    }

    /** The second model is a bonus: when it fails, the work goes on without it. */
    private String help(AgentTask task, Connection c, String role, String prompt, ToolRunner tools) throws InterruptedException {
        try { return ask(task, c, SystemPrompt.of(task, skills) + role, prompt, HELPER_TURNS, tools); }
        catch (AiException e) {
            VibeCraft.LOGGER.warn("The second model did not help: {}", e.getMessage());
            return "";
        }
    }

    /** Runs the request on the first connection of the route that is available. */
    private String converse(AgentTask task, String prompt, ModelRouter.Route route) throws AiException, InterruptedException {
        Counted tools = new Counted(service.runner(task), new AtomicInteger());
        List<Connection> chain = route.chain();
        for (int i = 0; ; i++) {
            Connection c = chain.get(i);
            String text = conversation.before(prompt, c.local());
            if (tools.calls.get() > 0) text += "\n\n(Another model started on this and stopped half-way. Look at what already exists before you continue, and do not build anything twice.)";
            try {
                String answer = ask(task, c, SystemPrompt.of(task, skills), text, service.config.maxTurns, tools);
                connections.mark(c.id, Connections.State.READY, "Connected");
                return answer;
            } catch (AiException e) {
                if (!e.worthFallback()) throw e;
                connections.mark(c.id, Connections.State.FAILED, e.getMessage());
                if (i + 1 >= chain.size()) throw e;
                task.say(e.getMessage() + "\nContinuing with " + chain.get(i + 1).title() + ".");
            }
        }
    }

    private String ask(AgentTask task, Connection c, String system, String prompt, int turns, ToolRunner tools) throws AiException, InterruptedException {
        task.modelName = c.title();
        return Connections.backend(c).run(new AiBackend.Request(system, prompt, c.model, service.config.effort, turns), tools, task::isCancelled);
    }
}
