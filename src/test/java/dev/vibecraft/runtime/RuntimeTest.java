package dev.vibecraft.runtime;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.vibecraft.action.ActionRegistry;
import dev.vibecraft.action.Permission;
import dev.vibecraft.config.PilotConfig;
import dev.vibecraft.tool.Schema;
import dev.vibecraft.tool.ToolException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class RuntimeTest {
    private static JsonObject json(String s) { return JsonParser.parseString(s).getAsJsonObject(); }

    @Test void rateLimiterRefills() {
        long[] now = {0};
        RateLimiter r = new RateLimiter(60, () -> now[0]);
        for (int i = 0; i < 60; i++) r.take();
        assertEquals("rate_limited", assertThrows(ToolException.class, r::take).code());
        now[0] += 1_000_000_000L;
        r.take();
        assertThrows(ToolException.class, r::take);
    }

    @Test void controlIsOffAndUnknownModesDeny(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("config.json");
        assertFalse(PilotConfig.load(file).aiControl, "off until the player says yes");
        ActionRegistry actions = new ActionRegistry();
        actions.in("test", Permission.BUILD).add("one", "x", Schema.object(), (t, a) -> null);
        actions.in("test", Permission.BUILD).add("two", "x", Schema.object(), (t, a) -> null);
        Files.writeString(file, "{\"permissions\":{\"build\":\"alow\"},\"actions\":{\"two\":\"ask\"}}");
        PilotConfig c = PilotConfig.load(file);
        assertEquals(Permission.Mode.DENY, c.mode(actions.require("one")), "a typing mistake must not allow anything");
        assertEquals(Permission.Mode.ASK, c.mode(actions.require("two")));
        assertThrows(IllegalStateException.class, () -> actions.in("other", Permission.READ).add("one", "x", Schema.object(), (t, a) -> null));
    }

    @Test void filtersCompareFields() {
        JsonObject e = json("{entity:'minecraft:pig',amount:2}");
        assertTrue(GameEvents.matches(null, e));
        assertTrue(GameEvents.matches(json("{entity:'pig'}"), e));
        assertFalse(GameEvents.matches(json("{entity:'cow'}"), e));
        assertFalse(GameEvents.matches(json("{player:'x'}"), e));
    }

    @Test void whatPlayersTypeCannotBreakOut() {
        JsonObject data = json("{player:'Ana',pos:[1,2,3]}");
        data.addProperty("text", "hi\" @a\n{x}'\\");
        assertEquals("[\"say Ana: hi ax\",[1,2,3]]", Automations.fill(JsonParser.parseString("['say {player}: {text}','{pos}']"), data).toString().replaceAll(" +", " "));
    }

    @Test void approvalsAreRemembered(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("approved.json");
        new Approvals(file).add(Approvals.hash("a"));
        assertTrue(new Approvals(file).has(Approvals.hash("a")));
        assertFalse(new Approvals(file).has(Approvals.hash("b")));
        Files.writeString(file, "broken");
        assertFalse(new Approvals(file).has(Approvals.hash("a")));
    }
}
