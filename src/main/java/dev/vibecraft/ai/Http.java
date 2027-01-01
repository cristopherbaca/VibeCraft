package dev.vibecraft.ai;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.stream.Stream;

/** Requests to a model service: retries, cancelling, dead connections and readable errors. Blocks; never call it on a game thread. */
public final class Http {
    private static final int ATTEMPTS = 4;
    /** Characters of an answer that is kept as text. Far above any real one. */
    private static final int MAX_TEXT = 64 << 20;
    private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build(); // follows no redirects, so a key goes nowhere else

    /** Takes one line of a streamed reply. */
    interface Lines {
        void accept(String line) throws AiException;
        /** False when the reply broke off, so that it is asked for again. Nothing has been run at that point. */
        boolean complete();
    }

    /** Keeps the text as it came. */
    private static final class Text implements Lines {
        private final StringBuilder all = new StringBuilder();

        @Override public void accept(String line) { if (all.length() < MAX_TEXT) all.append(line).append('\n'); }
        @Override public boolean complete() { return !all.isEmpty(); }
        @Override public String toString() { return all.toString(); }
    }

    /** The payload of a server-sent event line, or empty for any other line. */
    static String data(String line) { return line.startsWith("data:") ? line.substring(5).strip() : ""; }

    private final String name, base;
    private final Map<String, String> headers = new LinkedHashMap<>();
    private final Duration idle;
    private final String key;

    /** For services that take the key as "Authorization: Bearer ...". */
    static Http bearer(AiProvider p, Connection c, Supplier<String> secret) throws AiException { return new Http(p, c, secret, "Authorization", "Bearer ", Map.of()); }

    /** @param keyHeader header that carries the key, and what stands before the key in it */
    Http(AiProvider p, Connection c, Supplier<String> secret, String keyHeader, String prefix, Map<String, String> fixed) throws AiException {
        name = c.name.isBlank() ? p.title() : c.name;
        base = address(c.url());
        idle = Duration.ofSeconds(Math.clamp(c.timeoutSeconds, 5, 3600));
        String k = p.keyUse() == AiProvider.KeyUse.NONE ? null : secret.get();
        key = k == null || k.isBlank() ? "" : k.strip();
        if (key.isEmpty() && p.keyUse() == AiProvider.KeyUse.REQUIRED) throw new AiException(AiException.Kind.KEY, "No API key is saved for " + name + ". Run /vibe setup.");
        c.headers.forEach((h, v) -> { if (allowedHeader(h)) headers.put(h, v); });
        headers.putAll(fixed);
        if (!key.isEmpty()) {
            if (base.startsWith("http://") && !isLocal(base)) throw new AiException(AiException.Kind.BAD_REQUEST, "The address must start with https://, or your key could be read on the way.");
            headers.put(keyHeader, prefix + key);
        }
    }

    /** Extra headers are saved in a plain file, so the ones that usually carry a secret are refused. */
    public static boolean allowedHeader(String name) {
        return name.matches("[A-Za-z0-9-]{1,64}") && !name.toLowerCase(Locale.ROOT).matches("host|content-length|connection|expect|upgrade|content-type|authorization|proxy-.*|cookie|.*(key|token|secret|password).*");
    }

    interface Attempt<T> { T send() throws AiException, InterruptedException; }

    /** Repeats a request without an optional part when the service says it does not support it. @param optional words that name the parts in error messages */
    static <T> T adapting(Set<String> optional, Attempt<T> attempt) throws AiException, InterruptedException {
        while (true) {
            try { return attempt.send(); }
            catch (AiException e) {
                String message = e.getMessage().toLowerCase(Locale.ROOT);
                String part = e.kind != AiException.Kind.BAD_REQUEST ? null : optional.stream().filter(message::contains).findFirst().orElse(null);
                if (part == null) throw e;
                optional.remove(part);
            }
        }
    }

    /** "localhost" may become ::1 inside Minecraft, where Ollama and LM Studio do not listen. */
    public static String address(String url) throws AiException {
        String u = url.strip().replaceFirst("(?i)^(https?://)localhost(?=[:/]|$)", "$1127.0.0.1").replaceAll("/+$", "");
        try {
            URI uri = URI.create(u);
            if (uri.getHost() != null && ("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) && uri.getUserInfo() == null) return u;
        } catch (IllegalArgumentException e) { /* said below */ }
        throw new AiException(AiException.Kind.BAD_REQUEST, "That is not a usable address: it should look like http://127.0.0.1:11434 or https://example.com/v1");
    }

    /** This computer or the home network, judged without asking a name server. */
    public static boolean isLocal(String url) {
        try {
            String host = URI.create(url.strip()).getHost();
            if (host == null) return false;
            host = host.replaceAll("[\\[\\]]", "");
            if (host.equalsIgnoreCase("localhost") || host.endsWith(".local")) return true;
            if (!host.matches("[0-9.]+") && !host.contains(":")) return false;
            InetAddress a = InetAddress.getByName(host); // a literal address: nothing is looked up
            return a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress() || (a.getAddress()[0] & 0xFE) == 0xFC;
        } catch (IllegalArgumentException | IOException e) { return false; }
    }

    private HttpRequest.Builder request(String path) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path));
        headers.forEach(b::header);
        return b;
    }

    JsonObject get(String path) throws AiException, InterruptedException { return once(request(path).GET()); }
    JsonObject post(String path, JsonObject body) throws AiException, InterruptedException { return once(request(path).header("content-type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString()))); }

    /** Short questions such as the model list: one try, twenty seconds. */
    private JsonObject once(HttpRequest.Builder b) throws AiException, InterruptedException {
        HttpResponse<String> r;
        try { r = CLIENT.send(b.timeout(Duration.ofSeconds(20)).build(), HttpResponse.BodyHandlers.ofString()); }
        catch (IOException e) { throw offline(); }
        if (r.statusCode() != 200) throw failure(r.statusCode(), r.body());
        return object(r.body());
    }

    private JsonObject object(String text) throws AiException {
        try { return JsonParser.parseString(text).getAsJsonObject(); }
        catch (RuntimeException e) { throw new AiException(AiException.Kind.UNAVAILABLE, name + " sent an answer that is not JSON. Check the address."); }
    }

    /** Sends a whole request and waits for a whole reply, however long it takes. */
    JsonObject ask(String path, JsonObject body, BooleanSupplier cancelled) throws AiException, InterruptedException {
        return object(stream(path, body, cancelled, Text::new).toString());
    }

    <T extends Lines> T stream(String path, JsonObject body, BooleanSupplier cancelled, Supplier<T> reader) throws AiException, InterruptedException {
        HttpRequest request = request(path).header("content-type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
        for (int attempt = 1; ; attempt++) {
            if (cancelled.getAsBoolean()) throw new InterruptedException();
            var pending = CLIENT.sendAsync(request, HttpResponse.BodyHandlers.ofLines());
            try {
                HttpResponse<Stream<String>> response = await(pending, cancelled);
                try (Stream<String> lines = response.body()) {
                    if (response.statusCode() == 200) {
                        T out = reader.get();
                        read(lines, out, cancelled);
                        if (cancelled.getAsBoolean()) throw new InterruptedException();
                        if (out.complete()) return out;
                        if (attempt == ATTEMPTS) throw new AiException(AiException.Kind.UNAVAILABLE, name + " keeps breaking off its answers. Try again shortly.");
                        pause(1L << attempt, cancelled);
                        continue;
                    }
                    int status = response.statusCode();
                    Text error = new Text();
                    read(lines, error, cancelled);
                    AiException problem = failure(status, error.toString());
                    boolean retry = (status == 408 || status == 409 || status == 429 || status >= 500) && !problem.getMessage().contains("credit");
                    if (!retry || attempt == ATTEMPTS) throw problem;
                    pause(Math.min(response.headers().firstValue("retry-after").map(Http::seconds).orElse(1L << attempt), 60), cancelled);
                }
            } catch (IOException | UncheckedIOException e) {
                if (cancelled.getAsBoolean()) throw new InterruptedException();
                if (attempt == ATTEMPTS || e instanceof ConnectException) throw offline(); // nobody listens there: waiting will not help
                pause(1L << attempt, cancelled);
            } finally { pending.cancel(true); }
        }
    }

    private <T> T await(CompletableFuture<T> f, BooleanSupplier cancelled) throws IOException, InterruptedException {
        long end = System.nanoTime() + Math.max(idle.toNanos(), Duration.ofMinutes(10).toNanos()); // some services answer only when they are done
        while (true) {
            try { return f.get(200, TimeUnit.MILLISECONDS); }
            catch (TimeoutException e) {
                if (cancelled.getAsBoolean()) throw new InterruptedException();
                if (System.nanoTime() > end) throw new IOException("no answer");
            } catch (ExecutionException e) { throw e.getCause() instanceof IOException io ? io : new IOException(e.getCause()); }
        }
    }

    private void read(Stream<String> lines, Lines out, BooleanSupplier cancelled) throws AiException, InterruptedException {
        AtomicLong last = new AtomicLong(System.nanoTime());
        Thread guard = Thread.ofVirtual().start(() -> {
            try {
                while (!cancelled.getAsBoolean() && System.nanoTime() - last.get() < idle.toNanos()) Thread.sleep(100);
                lines.close(); // unblocks the reader below
            } catch (InterruptedException e) { /* the reply is complete */ }
        });
        try {
            for (Iterator<String> it = lines.iterator(); it.hasNext(); ) {
                if (cancelled.getAsBoolean()) throw new InterruptedException();
                String line = it.next();
                last.set(System.nanoTime());
                try { out.accept(line); }
                catch (RuntimeException e) { throw new AiException(AiException.Kind.UNAVAILABLE, name + " sent an answer VibeCraft does not understand."); }
            }
        } finally { guard.interrupt(); }
    }

    private static void pause(long seconds, BooleanSupplier cancelled) throws InterruptedException {
        for (long i = 0; i < seconds * 10; i++) { if (cancelled.getAsBoolean()) throw new InterruptedException(); Thread.sleep(100); }
    }

    AiException offline() { return new AiException(AiException.Kind.UNAVAILABLE, isLocal(base) ? "Could not reach " + name + " at " + base + ". Is it running?" : "Could not reach " + name + ". Check your internet connection."); }

    AiException failure(int status, String body) {
        String detail = "";
        try {
            JsonElement error = JsonParser.parseString(body).getAsJsonObject().get("error");
            detail = error.isJsonObject() ? error.getAsJsonObject().get("message").getAsString() : error.getAsString();
        } catch (RuntimeException e) { /* not every service explains itself in JSON; the status says enough */ }
        if (key.length() > 3) detail = detail.replace(key, "***");
        detail = detail.replaceAll("\\b(sk-|AIza)[A-Za-z0-9_*.-]{6,}", "***"); // some services repeat part of the key
        if (detail.length() > 400) detail = detail.substring(0, 400) + "...";
        boolean broke = body.contains("insufficient_quota") || detail.contains("credit balance");
        if (broke) return new AiException(AiException.Kind.LIMIT, name + ": this account has no API credit left. API use is billed separately from chat subscriptions.");
        return switch (status) {
            case 401 -> new AiException(AiException.Kind.KEY, name + " rejected the key. Run /vibe setup to replace it.");
            case 403 -> new AiException(AiException.Kind.KEY, name + " does not allow this key to do that. " + detail);
            case 404 -> new AiException(AiException.Kind.UNAVAILABLE, name + " does not know this model or address. " + detail);
            case 429 -> new AiException(AiException.Kind.LIMIT, name + ": rate limit reached. Wait a minute and try again. " + detail);
            case 503, 529 -> new AiException(AiException.Kind.UNAVAILABLE, name + " is overloaded right now. Try again shortly.");
            default -> new AiException(status >= 500 ? AiException.Kind.UNAVAILABLE : AiException.Kind.BAD_REQUEST, name + " returned error " + status + ". " + detail);
        };
    }

    private static long seconds(String s) { try { return Long.parseLong(s.strip()); } catch (NumberFormatException e) { return 5; } }
}
