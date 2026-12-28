package dev.vibecraft.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/** The agent loop shared by all services that speak through a {@link ModelSession}. */
final class SessionBackend implements AiBackend {
    private final ModelSession.Factory factory;
    private final boolean textTools;

    SessionBackend(ModelSession.Factory factory, boolean textTools) {
        this.factory = factory;
        this.textTools = textTools;
    }

    @Override
    public String run(Request request, ToolRunner tools, BooleanSupplier cancelled) throws AiException, InterruptedException {
        ModelSession session = textTools && !tools.definitions().isEmpty() ? new TextToolSession(factory, request, tools.definitions()) : factory.open(request, tools.definitions(), null);
        session.user(request.prompt());
        boolean nudged = false;
        for (int turn = 0; turn < request.maxTurns(); turn++) {
            ModelSession.Reply reply = session.next(cancelled);
            if (reply.cutOff()) { // a call that was cut off must not run
                session.results(reply.calls(), reply.calls().stream().map(c -> new ToolRunner.Result("Not run: your message was cut off.", true)).toList());
                session.user("Your last message was cut off. Continue in smaller steps.");
                continue;
            }
            if (reply.calls().isEmpty()) {
                if (!reply.text().isBlank() || nudged) return reply.text().strip();
                nudged = true; // small models sometimes send nothing at all
                session.user("Your answer was empty. Continue, or say in one sentence what you did.");
                continue;
            }
            List<ToolRunner.Result> results = new ArrayList<>();
            for (ModelSession.Call c : reply.calls()) {
                if (cancelled.getAsBoolean()) throw new InterruptedException();
                results.add(c.problem() != null ? new ToolRunner.Result(c.problem(), true) : tools.run(c.name(), c.args()));
            }
            session.results(reply.calls(), results);
        }
        throw new AiException("Stopped after " + request.maxTurns() + " steps without finishing. Everything built so far is still there; /vibe undo reverts it.");
    }
}
