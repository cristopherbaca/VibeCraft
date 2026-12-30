package dev.vibecraft.ui;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import dev.vibecraft.mod.VibeCraft;
import dev.vibecraft.runtime.ClientBridge;
import dev.vibecraft.tool.Json;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.neoforged.neoforge.network.PacketDistributor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** The client's half of {@link ClientBridge}. A short, fixed list: a server cannot make a client do anything else. */
final class ClientActions {
    private ClientActions() {}

    static void run(ClientBridge.Request r) {
        ClientBridge.Reply reply;
        try { reply = new ClientBridge.Reply(r.id(), true, run(Minecraft.getInstance(), r.name(), JsonParser.parseString(r.args()).getAsJsonObject()).toString()); }
        catch (Exception e) {
            VibeCraft.LOGGER.warn("Client action {} failed", r.name(), e);
            reply = new ClientBridge.Reply(r.id(), false, new JsonPrimitive("The game could not do it: " + e.getClass().getSimpleName()).toString());
        }
        PacketDistributor.sendToServer(reply);
    }

    private static JsonObject run(Minecraft mc, String name, JsonObject a) throws IOException {
        switch (name) {
            case "get_client_view" -> { }
            case "set_client_view" -> {
                if (a.has("camera")) mc.options.setCameraType(switch (a.get("camera").getAsString()) { case "behind" -> CameraType.THIRD_PERSON_BACK; case "front" -> CameraType.THIRD_PERSON_FRONT; default -> CameraType.FIRST_PERSON; });
                if (a.has("hud")) mc.options.hideGui = !a.get("hud").getAsBoolean();
                if (a.has("fov")) mc.options.fov().set(a.get("fov").getAsInt());
            }
            case "take_screenshot" -> {
                Path dir = mc.gameDirectory.toPath().resolve("screenshots");
                Files.createDirectories(dir);
                String file = "vibecraft-" + a.get("name").getAsString().replaceAll("[^a-z0-9_-]", "") + ".png";
                try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                    image.writeToFile(dir.resolve(file));
                    return Json.object("file", "screenshots/" + file, "width", image.getWidth(), "height", image.getHeight());
                }
            }
            default -> throw new IOException("Unknown client action");
        }
        return Json.object("camera", switch (mc.options.getCameraType()) { case FIRST_PERSON -> "first_person"; case THIRD_PERSON_BACK -> "behind"; case THIRD_PERSON_FRONT -> "front"; }, "hud", !mc.options.hideGui, "fov", mc.options.fov().get(),
                "screen", mc.screen == null ? "none" : mc.screen.getClass().getSimpleName().toLowerCase(Locale.ROOT), "fps", mc.getFps(), "render_distance", mc.options.getEffectiveRenderDistance(), "language", mc.getLanguageManager().getSelected());
    }
}
