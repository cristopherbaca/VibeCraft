package dev.vibebuilding.world;

import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

/** Spreads large batches of world changes over many server ticks so the game never freezes. */
public final class TickQueue {
    private static final long BUDGET_NANOS = 20_000_000;

    private record Batch(ArrayDeque<Runnable> jobs, BooleanSupplier cancelled, CompletableFuture<Void> done, int pace) {}

    private final ArrayDeque<Batch> batches = new ArrayDeque<>();
    private final int perTick;

    public TickQueue(int perTick) { this.perTick = perTick; }

    public synchronized CompletableFuture<Void> submit(List<Runnable> jobs, BooleanSupplier cancelled) { return submit(jobs, cancelled, Integer.MAX_VALUE); }

    /** @param pace most jobs of this batch in one tick, so players can watch */
    public synchronized CompletableFuture<Void> submit(List<Runnable> jobs, BooleanSupplier cancelled, int pace) {
        Batch b = new Batch(new ArrayDeque<>(jobs), cancelled, new CompletableFuture<>(), Math.max(1, pace));
        batches.add(b);
        return b.done;
    }

    /** Call once per server tick, on the server thread. */
    public void tick() {
        long end = System.nanoTime() + BUDGET_NANOS;
        int left = perTick;
        while (left > 0 && System.nanoTime() < end) {
            Batch b;
            synchronized (this) { b = batches.peek(); }
            if (b == null) return;
            if (b.cancelled.getAsBoolean()) {
                finish(b);
                b.done.cancel(false);
                continue;
            }
            int paced = b.pace;
            try {
                while (left > 0 && paced-- > 0 && !b.jobs.isEmpty() && System.nanoTime() < end) {
                    b.jobs.poll().run();
                    left--;
                }
                if (b.jobs.isEmpty()) {
                    finish(b);
                    b.done.complete(null);
                } else if (paced <= 0) return;
            } catch (RuntimeException e) {
                finish(b);
                b.done.completeExceptionally(e);
            }
        }
    }

    public synchronized void clear() {
        batches.forEach(b -> b.done.cancel(false));
        batches.clear();
    }

    private synchronized void finish(Batch b) { batches.remove(b); }
}
