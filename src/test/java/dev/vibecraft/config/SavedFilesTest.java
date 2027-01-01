package dev.vibecraft.config;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import dev.vibecraft.runtime.Approvals;
import dev.vibecraft.runtime.Automations;
import dev.vibecraft.script.ScriptManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Files that were damaged, written by hand, or came with a world from somewhere else. None of them may stop the game from starting. */
class SavedFilesTest {
    @TempDir Path dir;
    private Approvals approvals;

    @BeforeEach void open() throws Exception { approvals = new Approvals(dir.resolve("approved.json")); }

    private static List<String> ids(JsonArray list) { return list.asList().stream().map(JsonElement::getAsJsonObject).map(o -> o.get("id").getAsString()).toList(); }

    @Test void writingReplacesTheWholeFile() throws Exception {
        Path file = dir.resolve("new/folder/a.json");
        SafeFiles.write(file, "a long first text");
        SafeFiles.write(file, "ñ");
        assertEquals("ñ", Files.readString(file));
        try (var all = Files.list(file.getParent())) { assertEquals(List.of(file), all.toList(), "nothing else is left behind"); }
    }

    @Test void nullSettingsBecomeTheDefaults() throws Exception {
        Path file = dir.resolve("config.json");
        Files.writeString(file, "{\"buildSpeed\":null,\"effort\":null,\"provider\":null,\"model\":null,\"permissions\":null,\"actions\":null,\"maxRadius\":5}");
        PilotConfig c = PilotConfig.load(file), d = new PilotConfig();
        assertEquals(List.of(d.buildSpeed, d.effort, d.provider, d.model), List.of(c.buildSpeed, c.effort, c.provider, c.model));
        assertEquals(16, c.maxRadius);
        assertTrue(c.permissions.isEmpty() && c.actions.isEmpty());
        c.save();
        assertEquals(16, PilotConfig.load(file).maxRadius);
    }

    @Test void damagedAutomationsAreLeftOutButKept() throws Exception {
        Path file = dir.resolve("automations.json");
        String step = "\"steps\":[{\"action\":\"wait\"}]", place = "\"dimension\":\"minecraft:overworld\",\"origin\":[1,2,3]";
        String saved = "[null,"
                + "{\"id\":\"good\",\"every\":20," + step + "," + place + "},"
                + "{\"id\":\"rule\",\"mechanic\":\"damage\",\"factor\":2},"
                + "{\"id\":\"no_place\",\"every\":20," + step + "},"
                + "{\"id\":\"bad_dimension\",\"every\":20," + step + ",\"dimension\":\"Not A Place\",\"origin\":[1,2,3]},"
                + "{\"id\":\"short_origin\",\"every\":20," + step + ",\"dimension\":\"minecraft:overworld\",\"origin\":[1]},"
                + "{\"id\":\"null_step\",\"every\":20,\"steps\":[null]," + place + "},"
                + "{\"id\":\"null_steps\",\"every\":20,\"steps\":null," + place + "},"
                + "{\"id\":\"bad_event\",\"event\":\"nothing_like_it\"," + step + "," + place + "},"
                + "{\"id\":\"bad_rule\",\"mechanic\":\"nothing_like_it\"},"
                + "{\"id\":\"Bad Id\",\"every\":20," + step + "," + place + "}]";
        Files.writeString(file, saved);
        assertEquals(List.of("good", "rule"), ids(new Automations(null, file, approvals).list()));
        assertEquals(saved, Files.readString(dir.resolve("automations.json.broken")), "the next save would otherwise lose the rest");
    }

    @Test void unreadableAutomationsAreKept() throws Exception {
        Path file = dir.resolve("automations.json");
        Files.writeString(file, "[{oops");
        assertTrue(new Automations(null, file, approvals).list().isEmpty());
        assertEquals("[{oops", Files.readString(dir.resolve("automations.json.broken")));
    }

    @Test void oneDamagedScriptDoesNotHideTheOthers() throws Exception {
        Path scripts = Files.createDirectories(dir.resolve("scripts"));
        String good = "{\"description\":\"d\",\"permissions\":[\"build\"],\"dimension\":\"minecraft:overworld\",\"origin\":[0,0,0]}";
        for (String id : List.of("a_bytes", "b_dimension", "c_origin", "d_json", "e_nulls", "f_permission", "g_good")) Files.writeString(scripts.resolve(id + ".js"), "1");
        Files.write(scripts.resolve("a_bytes.json"), new byte[]{'{', (byte) 0xC3, (byte) 0x28, '}'});
        Files.writeString(scripts.resolve("b_dimension.json"), "{\"dimension\":\"Not A Place\"}");
        Files.writeString(scripts.resolve("c_origin.json"), "{\"origin\":null}");
        Files.writeString(scripts.resolve("d_json.json"), "{oops");
        Files.writeString(scripts.resolve("e_nulls.json"), "{\"description\":null,\"permissions\":null,\"autostart\":true}");
        Files.writeString(scripts.resolve("f_permission.json"), "{\"permissions\":[\"nothing_like_it\",\"read\"]}");
        Files.writeString(scripts.resolve("g_good.json"), good);
        ScriptManager manager = new ScriptManager(null, scripts, approvals);
        assertEquals(List.of("e_nulls", "f_permission", "g_good"), ids(manager.list()));
        assertEquals("[\"read\"]", manager.list().get(1).getAsJsonObject().get("permissions").toString());
        manager.start(); // e_nulls asks to be started, but nobody approved it
    }
}
