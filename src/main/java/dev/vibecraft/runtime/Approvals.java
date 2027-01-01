package dev.vibecraft.runtime;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import dev.vibecraft.config.SafeFiles;
import dev.vibecraft.mod.VibeCraft;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Fingerprints of the scripts and automations that may run on this installation. They are kept with the settings, not in the
 * world: a world from somewhere else can bring scripts along, but not the approval to run them.
 */
public final class Approvals {
    /** The oldest are forgotten, so the file cannot grow forever. */
    private static final int MAX_HASHES = 2000;

    private final Path file;
    private final Set<String> hashes = new LinkedHashSet<>();

    public Approvals(Path file) throws IOException {
        this.file = file;
        if (!Files.exists(file)) return;
        try {
            String[] saved = new Gson().fromJson(Files.readString(file), String[].class);
            if (saved != null) hashes.addAll(Arrays.asList(saved));
        } catch (JsonParseException e) { VibeCraft.LOGGER.warn("{} is damaged; scripts have to be approved again", file); }
    }

    public static String hash(String text) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    public synchronized boolean has(String hash) { return hashes.contains(hash); }

    public synchronized void add(String hash) throws IOException {
        if (!hashes.add(hash)) return;
        while (hashes.size() > MAX_HASHES) hashes.remove(hashes.iterator().next());
        SafeFiles.write(file, new Gson().toJson(hashes));
    }
}
