package dev.vibecraft.runtime;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.vibecraft.mod.VibeCraft;
import dev.vibecraft.tool.Json;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Everything that was tried, whether it worked or not: the last entries in memory, all of them as JSON lines in a file. */
public final class AuditLog implements AutoCloseable {
    private static final int KEEP = 500, MAX_TEXT = 600, MAX_NAME = 80;
    private static final long MAX_FILE = 5L * 1024 * 1024;

    public record Entry(long id, Instant time, Source source, String who, String action, String input, String outcome, String message, long millis, int blocks) {
        JsonObject json() {
            return Json.object("id", id, "time", time, "source", source.name().toLowerCase(Locale.ROOT), "by", who, "action", action, "input", input, "outcome", outcome,
                    "message", message.isEmpty() ? null : message, "ms", millis, "blocks", blocks == 0 ? null : blocks);
        }
    }

    private final ArrayDeque<Entry> recent = new ArrayDeque<>();
    /** Null when the owner turned the file off. */
    private final Path file;
    private final ExecutorService writer = Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("VibeCraft audit log").factory());
    private long next = 1;

    public AuditLog(Path file) { this.file = file; }

    void add(Source source, String who, String action, JsonObject input, ActionResult r, long millis, int blocks) {
        String shown = cut(String.valueOf(input), MAX_TEXT); // inputs can be megabytes, so not while others wait
        synchronized (this) {
            Entry e = new Entry(next++, Instant.now(), source, who, cut(action, MAX_NAME), shown, r.code(), cut(r.message(), MAX_TEXT), millis, blocks);
            recent.add(e);
            if (recent.size() > KEEP) recent.removeFirst();
            if (file != null && !writer.isShutdown()) writer.execute(() -> write(e));
        }
    }

    private static String cut(String s, int max) { return s.length() > max ? s.substring(0, max) + "...(cut)" : s; }

    private void write(Entry e) {
        try {
            Files.createDirectories(file.getParent());
            if (Files.exists(file) && Files.size(file) > MAX_FILE) Files.move(file, file.resolveSibling(file.getFileName() + ".old"), StandardCopyOption.REPLACE_EXISTING);
            Files.writeString(file, e.json() + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ex) { VibeCraft.LOGGER.warn("The action log could not be written: {}", ex.getMessage()); }
    }

    /** Newest first. */
    public synchronized List<Entry> last(int n, boolean onlyFailures) {
        return recent.reversed().stream().filter(e -> !onlyFailures || !e.outcome.equals("ok")).limit(n).toList();
    }

    public JsonArray json(int n, boolean onlyFailures) {
        JsonArray a = new JsonArray();
        last(n, onlyFailures).forEach(e -> a.add(e.json()));
        return a;
    }

    @Override public synchronized void close() { writer.shutdown(); }
}
