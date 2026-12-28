package dev.vibecreator.auth;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** Keeps the API key in the macOS login Keychain. Elsewhere, only the ANTHROPIC_API_KEY variable is used. */
public final class CredentialStore {
    private static final String SERVICE = "VibeCreator", OLD_SERVICE = "VibeBuilding"; // the name before version 2.0
    private static final String ACCOUNT = "anthropic-api-key";

    private CredentialStore() {}

    public static boolean canSave() { return System.getProperty("os.name", "").startsWith("Mac"); }

    /** Null when no key is configured. The environment variable wins, as it does in Anthropic's own tools. */
    public static String load() {
        String env = System.getenv("ANTHROPIC_API_KEY");
        if (env != null && !env.isBlank()) return env.strip();
        if (!canSave()) return null;
        try {
            for (String service : new String[]{SERVICE, OLD_SERVICE}) {
                Output o = security(null, "find-generic-password", "-s", service, "-a", ACCOUNT, "-w");
                if (o.code == 0 && !o.text.isBlank()) return o.text.strip();
            }
            return null;
        } catch (IOException e) {
            return null;
        }
    }

    public static void save(String key) throws IOException {
        if (!key.matches("[A-Za-z0-9_-]{20,300}")) throw new IOException("That does not look like an API key.");
        if (!canSave()) throw new IOException("Saving keys is only supported on macOS. Set ANTHROPIC_API_KEY instead.");
        // Commands go through stdin so the key never appears in the process list.
        Output o = security("add-generic-password -U -s " + SERVICE + " -a " + ACCOUNT + " -w " + key + "\n", "-i");
        if (o.code != 0 || !key.equals(loadSaved())) throw new IOException("The Keychain did not accept the key.");
    }

    public static void delete() throws IOException {
        if (canSave()) for (String service : new String[]{SERVICE, OLD_SERVICE}) security(null, "delete-generic-password", "-s", service, "-a", ACCOUNT);
    }

    private static String loadSaved() throws IOException { return security(null, "find-generic-password", "-s", SERVICE, "-a", ACCOUNT, "-w").text.strip(); }

    private record Output(int code, String text) {}

    private static Output security(String stdin, String... args) throws IOException {
        String[] command = new String[args.length + 1];
        command[0] = "/usr/bin/security";
        System.arraycopy(args, 0, command, 1, args.length);
        Process p = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        try (var in = p.getOutputStream()) { if (stdin != null) in.write(stdin.getBytes(StandardCharsets.UTF_8)); }
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        try {
            if (!p.waitFor(30, TimeUnit.SECONDS)) { p.destroyForcibly(); throw new IOException("The Keychain did not respond."); }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted");
        }
        return new Output(p.exitValue(), out);
    }
}
