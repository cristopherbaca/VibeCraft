package dev.createpilot.agent;

import dev.createpilot.config.PilotConfig;
import dev.createpilot.tool.ToolException;
import dev.createpilot.world.BuildHistory;
import dev.createpilot.world.TickQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** One /claude request: where it runs, what it may touch, and what it has changed. */
public final class AgentTask {
    public final ServerLevel level;
    public final BlockPos origin;
    public final Direction facing;
    public final PilotConfig config;
    public final BuildHistory history;
    public final boolean readOnly;
    private final TickQueue queue;
    private final Consumer<String> chat;
    private final SynchronousQueue<String> answers = new SynchronousQueue<>();
    private final List<Predicate<BlockPos>> extraAreas = new ArrayList<>();
    private volatile boolean cancelled;
    private volatile boolean waiting;
    public volatile String stage = "Starting";
    public volatile String activity = "thinking";
    public volatile int placed;
    public volatile boolean planned;
    /** Receives what is happening right now; empty when finished. */
    public volatile Consumer<String> status = s -> { };
    public final long startedNanos = System.nanoTime();

    public AgentTask(ServerLevel level, BlockPos origin, Direction facing, PilotConfig config, TickQueue queue, boolean readOnly, Consumer<String> chat) {
        this.level = level;
        this.origin = origin;
        this.facing = facing;
        this.config = config;
        this.queue = queue;
        this.readOnly = readOnly;
        this.chat = chat;
        this.history = new BuildHistory(level);
    }

    public void say(String message) { chat.accept(message); }
    public void cancel() { cancelled = true; }
    public boolean isCancelled() { return cancelled; }

    /** Runs on the server thread and waits for the result. */
    public <T> T onServer(Supplier<T> work) throws InterruptedException { return await(level.getServer().submit(work)); }

    /** Runs many small jobs spread over ticks and waits for all of them. */
    public void inTicks(List<Runnable> jobs) throws InterruptedException { await(queue.submit(jobs, this::isCancelled)); }

    private <T> T await(CompletableFuture<T> future) throws InterruptedException {
        while (true) {
            try {
                return future.get(200, TimeUnit.MILLISECONDS);
            } catch (TimeoutException e) {
                if (cancelled || !level.getServer().isRunning()) throw new InterruptedException();
            } catch (java.util.concurrent.CancellationException e) {
                throw new InterruptedException();
            } catch (ExecutionException e) {
                Throwable cause = e.getCause() instanceof CompletionException c && c.getCause() != null ? c.getCause() : e.getCause();
                if (cause instanceof RuntimeException r) throw r;
                throw new IllegalStateException(cause);
            }
        }
    }

    public void sleepTicks(int ticks) throws InterruptedException {
        long end = onServer(level::getGameTime) + ticks;
        long giveUp = System.nanoTime() + TimeUnit.SECONDS.toNanos(30 + ticks / 5);
        while (onServer(level::getGameTime) < end) {
            if (cancelled || System.nanoTime() > giveUp) throw new InterruptedException();
            Thread.sleep(50);
        }
    }

    /** Asks the player something. Returns null when there is no answer within five minutes. */
    public String ask(String question) throws InterruptedException {
        say(question);
        waiting = true;
        try {
            for (int i = 0; i < 300 && !cancelled; i++) {
                String a = answers.poll(1, TimeUnit.SECONDS);
                if (a != null) return a;
            }
            if (cancelled) throw new InterruptedException();
            return null;
        } finally {
            waiting = false;
        }
    }

    /** @return false when no question is open */
    public boolean answer(String text) {
        try { return waiting && answers.offer(text, 500, TimeUnit.MILLISECONDS); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
    }

    public boolean isWaiting() { return waiting; }

    /** Allows interaction with (not building in) an area outside the radius, e.g. an assembled vehicle's own blocks. */
    public void allowInteraction(Predicate<BlockPos> area) { extraAreas.add(area); }

    public void checkBuild(BlockPos pos) {
        if (readOnly) throw new ToolException("This is an inspection. Nothing may be changed.");
        if (Math.abs(pos.getX() - origin.getX()) > config.maxRadius || Math.abs(pos.getZ() - origin.getZ()) > config.maxRadius)
            throw new ToolException("Position " + pos.toShortString() + " is more than " + config.maxRadius + " blocks from the player at " + origin.toShortString());
        if (level.isOutsideBuildHeight(pos))
            throw new ToolException("Position " + pos.toShortString() + " is outside the build height " + level.getMinBuildHeight() + ".." + (level.getMaxBuildHeight() - 1));
        if (!level.getWorldBorder().isWithinBounds(pos)) throw new ToolException("Position " + pos.toShortString() + " is outside the world border");
    }

    public void checkInteract(BlockPos pos) {
        if (extraAreas.stream().noneMatch(p -> p.test(pos))) checkBuild(pos);
        else if (readOnly) throw new ToolException("This is an inspection. Nothing may be changed.");
    }

    public void checkRead(BlockPos pos) {
        if (extraAreas.stream().anyMatch(p -> p.test(pos))) return;
        if (Math.abs(pos.getX() - origin.getX()) > config.maxRadius || Math.abs(pos.getZ() - origin.getZ()) > config.maxRadius)
            throw new ToolException("Position " + pos.toShortString() + " is more than " + config.maxRadius + " blocks from the player");
    }
}
