package dev.vibecraft.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;

import java.net.InetSocketAddress;
import java.util.*;

/** Stands in for an AI service: answers with prepared replies in order, and remembers what it was asked. */
final class FakeService implements AutoCloseable {
    record Seen(String method, String path, Map<String, List<String>> headers, JsonObject body) {
        String header(String name) { return headers.entrySet().stream().filter(e -> e.getKey().equalsIgnoreCase(name)).map(e -> e.getValue().getFirst()).findFirst().orElse(null); }
    }
    final List<Seen> seen = Collections.synchronizedList(new ArrayList<>());
    /** Text for status 200, or "404 {...}" for an error. */
    final Deque<String> replies = new ArrayDeque<>();
    /** Fixed answers for GET requests, by path. */
    final Map<String, String> pages = new HashMap<>();
    final List<String> calls = new ArrayList<>();
    private final HttpServer server;

    FakeService() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", x -> {
            String in = new String(x.getRequestBody().readAllBytes());
            seen.add(new Seen(x.getRequestMethod(), x.getRequestURI().toString(), new HashMap<>(x.getRequestHeaders()), in.isEmpty() ? null : JsonParser.parseString(in).getAsJsonObject()));
            String r = pages.getOrDefault(x.getRequestURI().getPath(), null);
            if (r == null) r = x.getRequestMethod().equals("GET") ? "404 {\"error\":{\"message\":\"no page\"}}" : replies.poll();
            if (r == null) r = "500 {}";
            int status = r.matches("(?s)\\d{3} .*") ? Integer.parseInt(r.substring(0, 3)) : 200;
            byte[] b = (status == 200 ? r : r.substring(4)).getBytes();
            x.sendResponseHeaders(status, b.length);
            x.getResponseBody().write(b);
            x.close();
        });
        server.start();
    }

    String url() { return "http://127.0.0.1:" + server.getAddress().getPort(); }
    @Override public void close() { server.stop(0); }

    Connection connection(String provider) {
        Connection c = new Connection();
        c.id = "t-" + provider;
        c.provider = provider;
        c.model = "m";
        c.baseUrl = url();
        return c;
    }

    final ToolRunner tools = new ToolRunner() {
        public JsonArray definitions() { return JsonParser.parseString("[{name:'place',description:'d',input_schema:{type:'object',properties:{x:{type:'integer'}}}}]").getAsJsonArray(); }
        public Result run(String n, JsonObject in) { calls.add(n + in); return new Result("done", false); }
    };

    String run(Connection c, String key) throws Exception { return c.provider().backend(c, () -> key).run(new AiBackend.Request("sys", "hi", c.model, "medium", 5), tools, () -> false); }

    List<Seen> posts() { return seen.stream().filter(s -> s.method.equals("POST")).toList(); }
}
