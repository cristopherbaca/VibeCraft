package dev.vibecraft.auth;

import com.sun.jna.platform.win32.Crypt32Util;
import dev.vibecraft.mod.VibeCraft;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Keeps API keys in the safe place the operating system offers: the Keychain on macOS, encryption tied to the user
 * account on Windows, the secret service on Linux. Never in a configuration file.
 */
public final class CredentialStore {
    private interface Vault {
        String get(String account) throws IOException;
        void put(String account, String key) throws IOException;
        void delete(String account) throws IOException;
    }

    private static final String SERVICE = "VibeCraft";
    /** Names under which versions before 3.0 saved their only account, the Claude key. */
    private static final String[] OLD_SERVICES = {SERVICE, "VibeCreator", "VibeBuilding"};
    /** Long enough to answer the system's question whether VibeCraft may use the key. */
    private static final int ANSWER_SECONDS = 120;
    private static final String OLD_ACCOUNT = "anthropic-api-key";
    private static final Vault VAULT = vault();
    private static final Map<String, String> CACHE = new ConcurrentHashMap<>();

    private CredentialStore() {}

    public static boolean canSave() { return VAULT != null; }

    /** Where keys go, for the setup screen. */
    public static String place() {
        return switch (VAULT) {
            case null -> "Keys cannot be saved safely on this system. Set an environment variable instead.";
            case Mac m -> "Saved in your macOS Keychain.";
            case Windows w -> "Saved encrypted for your Windows account.";
            default -> "Saved in your desktop's keyring.";
        };
    }

    /** Null when there is none. */
    public static String saved(String connection) {
        String hit = CACHE.computeIfAbsent(connection, c -> {
            if (VAULT == null) return "";
            try {
                String k = VAULT.get(c);
                return k == null ? "" : k.strip();
            } catch (IOException e) { // not remembered: the key store may only have been locked
                VibeCraft.LOGGER.warn("The key of \"{}\" could not be read: {}", c, e.getMessage());
                return null;
            }
        });
        return hit == null || hit.isEmpty() ? null : hit;
    }

    /** The key an earlier version saved for Claude, or null. */
    public static String oldClaudeKey() {
        if (!(VAULT instanceof Mac mac)) return null;
        for (String service : OLD_SERVICES) try {
            String k = mac.find(service, OLD_ACCOUNT);
            if (k != null) return k;
        } catch (IOException e) { VibeCraft.LOGGER.warn("The key of an earlier version could not be read: {}", e.getMessage()); }
        return null;
    }

    public static boolean valid(String key) { return key.matches("[A-Za-z0-9_.~+/=:-]{4,1000}"); }

    public static void save(String connection, String key) throws IOException {
        if (!valid(key)) throw new IOException("That does not look like an API key.");
        if (VAULT == null) throw new IOException(place());
        VAULT.put(connection, key);
        CACHE.remove(connection);
        if (!key.equals(saved(connection))) throw new IOException("The key could not be saved safely. Set an environment variable instead.");
    }

    public static void delete(String connection) throws IOException {
        CACHE.remove(connection);
        if (VAULT != null) VAULT.delete(connection);
    }

    public static void deleteOldClaudeKey() throws IOException {
        if (VAULT instanceof Mac) for (String service : OLD_SERVICES) run(null, "/usr/bin/security", "delete-generic-password", "-s", service, "-a", OLD_ACCOUNT);
    }

    private static Vault vault() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.startsWith("mac")) return new Mac();
        if (os.startsWith("windows")) return new Windows();
        for (String p : new String[]{"/usr/bin/secret-tool", "/usr/local/bin/secret-tool"}) if (Files.isExecutable(Path.of(p))) return new Linux(p);
        return null;
    }

    private record Mac() implements Vault {
        private static final String TOOL = "/usr/bin/security";
        private static final int NOT_FOUND = 44;

        String find(String service, String account) throws IOException {
            Output o = run(null, TOOL, "find-generic-password", "-s", service, "-a", account, "-w");
            if (o.code != 0 && o.code != NOT_FOUND) throw new IOException("The Keychain did not give out the key (error " + o.code + ").");
            return o.text.isBlank() ? null : o.text.strip();
        }
        @Override public String get(String account) throws IOException { return find(SERVICE, account); }
        @Override public void put(String account, String key) throws IOException {
            // Commands go through stdin so the key never appears in the process list.
            if (run("add-generic-password -U -s " + SERVICE + " -a " + account + " -w " + key + "\n", TOOL, "-i").code != 0) throw new IOException("The Keychain did not accept the key.");
        }
        @Override public void delete(String account) throws IOException { run(null, TOOL, "delete-generic-password", "-s", SERVICE, "-a", account); }
    }

    /** Files that only this Windows account can decrypt (DPAPI). They live outside the game folder, so sharing a modpack never includes them. */
    private record Windows() implements Vault {
        private static Path file(String account) {
            String base = System.getenv("LOCALAPPDATA");
            return Path.of(base == null ? System.getProperty("user.home") : base, "VibeCraft", account + ".key");
        }
        @Override public String get(String account) throws IOException {
            Path f = file(account);
            if (!Files.exists(f)) return null;
            try { return new String(Crypt32Util.cryptUnprotectData(Files.readAllBytes(f)), StandardCharsets.UTF_8); }
            catch (RuntimeException | LinkageError e) { throw new IOException("Windows could not decrypt the key.", e); }
        }
        @Override public void put(String account, String key) throws IOException {
            try {
                byte[] secret = Crypt32Util.cryptProtectData(key.getBytes(StandardCharsets.UTF_8));
                Files.createDirectories(file(account).getParent());
                Files.write(file(account), secret);
            } catch (RuntimeException | LinkageError e) { throw new IOException("Windows could not encrypt the key.", e); }
        }
        @Override public void delete(String account) throws IOException { Files.deleteIfExists(file(account)); }
    }

    private record Linux(String tool) implements Vault {
        @Override public String get(String account) throws IOException {
            Output o = run(null, tool, "lookup", "service", SERVICE, "account", account);
            return o.code == 0 ? o.text : null;
        }
        @Override public void put(String account, String key) throws IOException {
            if (run(key, tool, "store", "--label=VibeCraft " + account, "service", SERVICE, "account", account).code != 0) throw new IOException("The keyring did not accept the key.");
        }
        @Override public void delete(String account) throws IOException { run(null, tool, "clear", "service", SERVICE, "account", account); }
    }

    private record Output(int code, String text) {}

    private static Output run(String stdin, String... command) throws IOException {
        Process p = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        try {
            try (var in = p.getOutputStream()) { if (stdin != null) in.write(stdin.getBytes(StandardCharsets.UTF_8)); }
            // Waits before it reads, or the limit would not count. A key is far smaller than the pipe's buffer.
            if (!p.waitFor(ANSWER_SECONDS, TimeUnit.SECONDS)) throw new IOException("The key store did not respond.");
            return new Output(p.exitValue(), new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted", e);
        } finally { p.destroyForcibly(); }
    }
}
