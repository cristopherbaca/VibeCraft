package dev.vibebuilding.mcp;

import com.google.gson.*;
import dev.vibebuilding.ai.ToolRunner;
import dev.vibebuilding.skills.SkillRegistry;
import dev.vibebuilding.tool.*;
import org.junit.jupiter.api.*;

import java.net.URI;
import java.net.http.*;

import static org.junit.jupiter.api.Assertions.*;

class McpServerTest {
    private McpServer mcp;
    @BeforeEach void start() throws Exception {
        mcp = new McpServer(new ToolRunner() {
            public JsonArray definitions() { return JsonParser.parseString("[{name:'t',description:'d',input_schema:{type:'object'}}]").getAsJsonArray(); }
            public Result run(String n, JsonObject in) { return new Result(n + in, n.isEmpty()); }
        });
    }
    @AfterEach void stop() { mcp.close(); }

    private HttpResponse<String> post(String body, String token, String... header) throws Exception {
        var b = HttpRequest.newBuilder(URI.create(mcp.url())).POST(HttpRequest.BodyPublishers.ofString(body)).header("Authorization", "Bearer " + token);
        if (header.length > 0) b.headers(header);
        return HttpClient.newHttpClient().send(b.build(), HttpResponse.BodyHandlers.ofString());
    }
    @Test void refusesStrangers() throws Exception {
        assertEquals(401, post("{}", "wrong").statusCode());
        assertEquals(403, post("{}", mcp.token(), "Origin", "https://example.com").statusCode());
        assertEquals(400, post("not json", mcp.token()).statusCode());
    }
    @Test void listsAndCalls() throws Exception {
        assertTrue(post("{\"id\":1,\"method\":\"tools/list\"}", mcp.token()).body().contains("inputSchema"));
        assertTrue(post("{\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":\"t\",\"arguments\":{\"a\":1}}}", mcp.token()).body().contains("\"isError\":false"));
    }
    @Test void schemaRejectsBadArguments() {
        JsonObject s = Schema.object().req("n", Schema.integer(1, 5), "").opt("p", Schema.pos(), "").build();
        Schema.validate(s, JsonParser.parseString("{n:3,p:[1,2,3]}"), "");
        for (String bad : new String[]{"{}", "{n:9}", "{n:1.5}", "{n:'3'}", "{n:1,x:1}", "{n:1,p:[1,2]}", "{n:1,p:[1,2,3,4]}", "[]"})
            assertThrows(ToolException.class, () -> Schema.validate(s, JsonParser.parseString(bad), ""), bad);
    }
    @Test void builtInSkillsParse() throws Exception {
        String[] ids = new String(getClass().getResourceAsStream("/vibebuilding/skills/index.txt").readAllBytes()).split("\\s+");
        assertEquals(12, ids.length);
        for (String id : ids) assertEquals(id, SkillRegistry.parse(new String(getClass().getResourceAsStream("/vibebuilding/skills/" + id + ".md").readAllBytes())).id());
    }
}
