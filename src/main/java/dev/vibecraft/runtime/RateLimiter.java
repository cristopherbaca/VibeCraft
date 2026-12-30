package dev.vibecraft.runtime;

import dev.vibecraft.tool.ToolException;

import java.util.function.LongSupplier;

/** A bucket that refills evenly: short bursts pass, a runaway loop does not. */
public final class RateLimiter {
    private final double perNano, size;
    private final LongSupplier clock;
    private double left;
    private long last;

    public RateLimiter(int perMinute) { this(perMinute, System::nanoTime); }

    RateLimiter(int perMinute, LongSupplier clock) {
        this.clock = clock;
        size = left = perMinute;
        perNano = perMinute / 60e9;
        last = clock.getAsLong();
    }

    public synchronized void take() {
        long now = clock.getAsLong();
        left = Math.min(size, left + (now - last) * perNano);
        last = now;
        if (left < 1) throw new ToolException("rate_limited", "Too many actions. Wait " + Math.max(1, Math.round((1 - left) / perNano / 1e9)) + " s and try again; run fewer, larger steps.");
        left--;
    }
}
