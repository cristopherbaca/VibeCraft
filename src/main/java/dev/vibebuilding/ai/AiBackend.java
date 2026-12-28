package dev.vibebuilding.ai;

import java.util.function.BooleanSupplier;

/** Drives one request to completion, calling tools along the way. Implementations block the calling thread. */
public interface AiBackend {
    record Request(String system, String prompt, String model, String effort, int maxTurns) {}

    /** @return the AI's closing message */
    String run(Request request, ToolRunner tools, BooleanSupplier cancelled) throws AiException, InterruptedException;

    /** Cheap connectivity check. Returns a short description of what answered. */
    String test(String model) throws AiException, InterruptedException;
}
