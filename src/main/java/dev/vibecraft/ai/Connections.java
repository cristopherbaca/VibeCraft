package dev.vibecraft.ai;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonPrimitive;
import dev.vibecraft.auth.CredentialStore;
import dev.vibecraft.config.SafeFiles;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/** The saved AI connections, which one is active, and how requests are shared between them. config/vibecraft/connections.json */
public final class Connections {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public enum State { UNKNOWN, CHECKING, READY, FAILED }
    public record Status(State state, String text) {}

    /** Everything that is written to the file. */
    public static final class Data {
        public String active = "";
        /** Lets VibeCraft choose by task from {@link #roles}. Off: always the active connection. */
        public boolean autoRoute;
        /** Task kind (chat, build, engineering, private) to connection id. */
        public Map<String, String> roles = new TreeMap<>();
        /** Tried in order when a connection is unavailable. */
        public List<String> fallbacks = new ArrayList<>();
        /** Off unless the player turns it on: a second model plans before and reviews after big builds. */
        public boolean teamwork;
        public String helper = "";
        /** Whether MCP clients outside the game may use its tools: off, read or build. */
        public String externalMcp = "off";
        public int externalMcpPort = 8765;
        public List<Connection> connections = new ArrayList<>();
    }

    private final Path file;
    private Data data = new Data();
    private final Map<String, Status> status = new ConcurrentHashMap<>();

    private Connections(Path file) { this.file = file; }

    public synchronized String externalMcp() { return "read".equals(data.externalMcp) || "build".equals(data.externalMcp) ? data.externalMcp : "off"; }
    public synchronized int externalMcpPort() { return data.externalMcpPort > 1023 && data.externalMcpPort < 65536 ? data.externalMcpPort : 8765; }

    public static Connections load(Path file) throws IOException {
        Connections c = new Connections(file);
        if (Files.exists(file)) {
            try { c.data = GSON.fromJson(Files.readString(file), Data.class); }
            catch (JsonParseException e) { // keep it for repair instead of overwriting it later
                Files.move(file, file.resolveSibling(file.getFileName() + ".broken"), StandardCopyOption.REPLACE_EXISTING);
                org.slf4j.LoggerFactory.getLogger("VibeCraft").error("{} is not valid JSON and was renamed to {}.broken", file, file.getFileName());
            }
        }
        if (c.data == null) c.data = new Data();
        Data d = c.data, empty = new Data(); // parts missing from a file written by hand
        if (d.active == null) d.active = "";
        if (d.helper == null) d.helper = "";
        if (d.roles == null) d.roles = empty.roles;
        if (d.fallbacks == null) d.fallbacks = empty.fallbacks;
        if (d.connections == null) d.connections = empty.connections;
        c.data.connections.removeIf(x -> x == null || x.id == null || !x.id.matches("[a-z0-9-]{1,40}") || x.provider == null);
        d.connections.forEach(Connection::fill);
        return c;
    }

    /** Takes over the single provider of versions before 3.0. */
    public synchronized boolean adopt(String oldProvider, String model) throws IOException {
        String provider = switch (oldProvider) { case "api" -> "anthropic"; case "claude-code" -> "claude-code"; default -> ""; };
        if (provider.isEmpty() || !data.connections.isEmpty()) return false;
        Connection c = new Connection();
        c.id = provider.equals("anthropic") ? "claude" : provider;
        c.provider = provider;
        c.name = provider.equals("anthropic") ? "Claude" : "Claude Code";
        c.model = model;
        c.capabilities.tools = true;
        data.connections.add(c);
        data.active = c.id;
        write();
        return true;
    }

    private void write() throws IOException { SafeFiles.write(file, GSON.toJson(data)); }

    public synchronized List<Connection> all() { return data.connections.stream().map(Connection::copy).toList(); }
    public synchronized Connection find(String id) { return data.connections.stream().filter(c -> c.id.equals(id)).findFirst().map(Connection::copy).orElse(null); }
    public synchronized boolean isEmpty() { return data.connections.stream().allMatch(c -> c.model.isBlank()); }

    /** Null when nothing is set up. */
    public synchronized Connection active() {
        Connection c = find(data.active);
        return c != null ? c : data.connections.isEmpty() ? null : data.connections.getFirst().copy();
    }

    public synchronized boolean autoRoute() { return data.autoRoute; }
    public synchronized boolean teamwork() { return data.teamwork; }
    public synchronized String helper() { return data.helper; }
    public synchronized String role(String kind) { return data.roles.getOrDefault(kind, ""); }
    public synchronized List<String> fallbacks() { return List.copyOf(data.fallbacks); }

    public interface Change { void apply(Data d); }
    public synchronized void change(Change c) throws IOException { c.apply(data); write(); }

    public synchronized void use(String id) throws AiException, IOException {
        if (find(id) == null) throw new AiException("There is no connection called \"" + id + "\". Connections: " + String.join(", ", data.connections.stream().map(c -> c.id).toList()));
        data.active = id;
        write();
    }

    /** A free id such as "openai" or "openai-2". */
    public synchronized String newId(String provider) {
        String base = provider.equals("anthropic") ? "claude" : provider.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9-]", "");
        for (int i = 1; ; i++) {
            String id = i == 1 ? base : base + "-" + i;
            if (find(id) == null) return id;
        }
    }

    /** @param key a new key to store safely, or null to keep the saved one */
    public synchronized void save(Connection c, String key) throws AiException, IOException {
        Http.address(c.provider().usesNetwork() ? c.url() : "http://127.0.0.1");
        for (String h : c.headers.keySet()) if (!Http.allowedHeader(h)) throw new AiException("The header \"" + h + "\" cannot be used. Secrets belong in the API key field, not in a header.");
        Connection old = find(c.id);
        if (key != null && !key.isBlank()) CredentialStore.save(c.id, key.strip());
        else if (old != null && !host(old).equals(host(c))) CredentialStore.delete(c.id); // a key must never follow to another server
        Connection copy = c.copy();
        int at = -1;
        for (int i = 0; i < data.connections.size(); i++) if (data.connections.get(i).id.equals(c.id)) at = i;
        if (at < 0) {
            data.connections.add(copy);
            if (!data.fallbacks.isEmpty()) data.fallbacks.add(c.id);
        } else data.connections.set(at, copy);
        if (find(data.active) == null) data.active = c.id;
        write();
    }

    private static String host(Connection c) throws AiException { return c.provider + " " + (c.provider().usesNetwork() ? java.net.URI.create(Http.address(c.url())).getAuthority() : ""); }

    public synchronized void remove(String id) throws IOException {
        Connection c = find(id);
        if (c == null) return;
        data.connections.removeIf(x -> x.id.equals(id));
        data.fallbacks.remove(id);
        data.roles.values().removeIf(id::equals);
        if (data.helper.equals(id)) data.helper = "";
        if (data.active.equals(id)) data.active = data.connections.isEmpty() ? "" : data.connections.getFirst().id;
        status.remove(id);
        write();
        CredentialStore.delete(id);
        if (c.provider.equals("anthropic") && data.connections.stream().noneMatch(x -> x.provider.equals("anthropic"))) CredentialStore.deleteOldClaudeKey();
    }

    /** Saved key first, then the provider's usual environment variable, which is only ever sent to that provider's own address. */
    public static Supplier<String> key(Connection c) {
        return () -> {
            String own = System.getenv("VIBECRAFT_KEY_" + c.id.toUpperCase(Locale.ROOT).replace('-', '_'));
            if (own != null && !own.isBlank()) return own.strip();
            String saved = CredentialStore.saved(c.id);
            if (saved != null) return saved;
            try {
                AiProvider p = c.provider();
                if (p.keyVariable().isEmpty() || !c.url().equals(p.defaultUrl())) return null;
                String env = System.getenv(p.keyVariable());
                if (env != null && !env.isBlank()) return env.strip();
                return p.id().equals("anthropic") ? CredentialStore.oldClaudeKey() : null;
            } catch (AiException e) { return null; }
        };
    }

    public static AiBackend backend(Connection c) throws AiException { return c.provider().backend(c, key(c)); }

    public Status status(String id) { return status.getOrDefault(id, new Status(State.UNKNOWN, "Not checked yet")); }
    public void mark(String id, State s, String text) { status.put(id, new Status(s, text)); }

    /** Free check whether a connection answers: asks for the model list. Blocks. */
    public Status check(Connection c) throws InterruptedException {
        mark(c.id, State.CHECKING, "Checking...");
        Status s;
        try {
            List<ModelInfo> models = c.provider().models(c, key(c));
            boolean there = c.provider.equals("claude-code") || c.provider.equals("custom") || models.stream().anyMatch(m -> m.id().equals(c.model));
            s = there ? new Status(State.READY, "Connected") : new Status(State.FAILED, "Connected, but \"" + c.model + "\" is not in its model list.");
        } catch (AiException e) { s = new Status(State.FAILED, e.getMessage()); }
        status.put(c.id, s);
        return s;
    }

    /** What the setup test found. The capabilities belong into the saved connection. */
    public record Test(boolean ok, String message, Capabilities capabilities) {}

    private static final class Probe implements ToolRunner {
        static final String WORD = "obsidian", ANSWER = "lantern";
        boolean called;

        @Override public JsonArray definitions() {
            JsonObject schema = Wire.obj("type", "object", "properties", Wire.obj("word", Wire.obj("type", "string")), "required", Wire.array(new JsonPrimitive("word")), "additionalProperties", false);
            return Wire.array(Wire.obj("name", "connection_check", "description", "Checks the connection. Returns the matching word.", "input_schema", schema));
        }
        @Override public Result run(String name, JsonObject in) {
            if (!name.equals("connection_check") || !WORD.equalsIgnoreCase(Wire.str(in, "word"))) return new Result("Wrong tool or word.", true);
            called = true;
            return new Result(ANSWER, false);
        }
    }

    /** Asks the model to use one tool. Costs a few hundred tokens. Falls back to describing tools in text when the model cannot call them. Blocks. */
    public static Test test(Connection saved, Supplier<String> key) throws InterruptedException {
        Connection c = saved.copy();
        if (c.model.isBlank()) return new Test(false, "Choose a model first.", c.capabilities);
        try {
            Capabilities k = c.capabilities = inspect(c, key);
            Probe probe = new Probe();
            String answer = "";
            try { answer = ask(c, key, probe); }
            catch (AiException e) { if (k.needsTextTools() || !isAboutTools(e)) throw e; }
            if (!probe.called && !k.needsTextTools() && !c.provider.equals("anthropic") && !c.provider.equals("claude-code")) {
                k.tools = false; // from here on the tools are described in the text
                answer = ask(c, key, probe);
            }
            if (!probe.called) return new Test(true, "Connected, but the model did not manage to use a tool. It can chat, but probably not build. Try another model."
                    + (answer.isBlank() ? "" : " It said: " + answer.substring(0, Math.min(80, answer.length()))), k);
            k.toolsVerified = true;
            if (k.tools == null) k.tools = true;
            return new Test(true, k.needsTextTools() ? "Connected. This model has no tool calling of its own, so VibeCraft guides it through text. Expect simpler results." : "Connected. The model used a tool correctly.", k);
        } catch (AiException e) { return new Test(false, e.getMessage(), c.capabilities); }
    }

    private static Capabilities inspect(Connection c, Supplier<String> key) throws AiException, InterruptedException {
        Capabilities k;
        try { k = c.provider().inspect(c, key); }
        catch (AiException e) {
            if (e.kind != AiException.Kind.UNAVAILABLE || e.getMessage().startsWith("Could not reach")) throw e;
            k = new Capabilities(); // no model information there: the test itself tells
        }
        k.toolsVerified = false;
        return k;
    }

    private static boolean isAboutTools(AiException e) { return e.kind == AiException.Kind.BAD_REQUEST && e.getMessage().toLowerCase(Locale.ROOT).contains("tool"); }

    private static String ask(Connection c, Supplier<String> key, Probe probe) throws AiException, InterruptedException {
        var request = new AiBackend.Request("You test a connection. Follow the instruction exactly.",
                "Use the tool connection_check with the word \"" + Probe.WORD + "\". Then reply with only the word it returned.", c.model, "low", 4);
        return c.provider().backend(c, key).run(request, probe, () -> Thread.currentThread().isInterrupted());
    }

    /** Ollama and LM Studio at their usual addresses on this computer. */
    public static List<Connection> findLocal() throws InterruptedException {
        List<Connection> out = new ArrayList<>();
        for (AiProvider p : Providers.all()) {
            if (!p.runsLocally()) continue;
            Connection c = new Connection();
            c.id = c.provider = p.id();
            c.name = p.title();
            try {
                List<ModelInfo> models = p.models(c, () -> null);
                if (!models.isEmpty()) c.model = models.getFirst().id();
                out.add(c);
            } catch (AiException notRunning) { /* this is how we find out */ }
        }
        return out;
    }
}
