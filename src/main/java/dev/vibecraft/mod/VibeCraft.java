package dev.vibecraft.mod;

import com.mojang.logging.LogUtils;
import dev.vibecraft.agent.PilotService;
import dev.vibecraft.ai.Connections;
import dev.vibecraft.command.ClaudeCommand;
import dev.vibecraft.game.GameTools;
import dev.vibecraft.item.SmashPayload;
import dev.vibecraft.item.Superman;
import dev.vibecraft.item.VibeGear;
import dev.vibecraft.ui.BuildPayload;
import dev.vibecraft.ui.ChatPayload;
import dev.vibecraft.ui.Selections;
import dev.vibecraft.ui.ClientHooks;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.slf4j.Logger;

import java.io.IOException;

@Mod(VibeCraft.MOD_ID)
public final class VibeCraft {
    public static final String MOD_ID = "vibecraft";
    public static final Logger LOGGER = LogUtils.getLogger();
    private static volatile PilotService service;
    private static Connections connections;

    public VibeCraft(IEventBus modBus) {
        modBus.addListener((RegisterPayloadHandlersEvent e) -> e.registrar("1").optional().playToClient(BuildPayload.TYPE, BuildPayload.CODEC, (p, ctx) -> ClientHooks.receive(p))
                .playToClient(ChatPayload.TYPE, ChatPayload.CODEC, (p, ctx) -> ClientHooks.receive(p))
                .playToServer(dev.vibecraft.item.Abilities.Change.TYPE, dev.vibecraft.item.Abilities.Change.CODEC, (p, ctx) -> dev.vibecraft.item.Abilities.change(ctx.player(), p))
                .playToServer(dev.vibecraft.item.Navigator.Action.TYPE, dev.vibecraft.item.Navigator.Action.CODEC, (p, ctx) -> dev.vibecraft.item.Navigator.act(ctx.player(), p))
                .playToClient(dev.vibecraft.runtime.ClientBridge.Request.TYPE, dev.vibecraft.runtime.ClientBridge.Request.CODEC, (p, ctx) -> ClientHooks.receive(p))
                .playToServer(dev.vibecraft.runtime.ClientBridge.Reply.TYPE, dev.vibecraft.runtime.ClientBridge.Reply.CODEC, (p, ctx) -> dev.vibecraft.runtime.ClientBridge.receive(ctx.player(), p))
                .playToServer(SmashPayload.TYPE, SmashPayload.CODEC, (p, ctx) -> { if (ctx.player() instanceof net.minecraft.server.level.ServerPlayer player) Superman.smash(player, p); }));
        VibeGear.register(modBus);
        Superman.register();
        NeoForge.EVENT_BUS.addListener(GameTools::onJoin);
        NeoForge.EVENT_BUS.addListener(dev.vibecraft.game.EntityBehaviors::onJoin);
        dev.vibecraft.runtime.GameEvents.listen();
        dev.vibecraft.runtime.Mechanics.listen();
        NeoForge.EVENT_BUS.addListener(ClaudeCommand::register);
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e) -> {
            dev.vibecraft.item.GearPolicy.load(net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get().resolve("vibecraft/equipment.json"));
            try { service = new PilotService(e.getServer()); }
            catch (IOException | java.io.UncheckedIOException ex) { LOGGER.error("VibeCraft could not start", ex); }
            dev.vibecraft.mcp.ExternalMcp.apply(e.getServer(), service, connections());
        });
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> { dev.vibecraft.mcp.ExternalMcp.stop(); if (service != null) service.shutdown(); service = null; Selections.reset(); });
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e) -> { if (service != null) service.tick(); });
        if (FMLEnvironment.dist.isClient()) ClientHooks.init(modBus);
    }

    /** The AI connections. Available from the main menu too, unlike {@link #service()}. */
    public static synchronized Connections connections() {
        if (connections == null) {
            try {
                var dir = dev.vibecraft.config.ConfigDir.open(net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get());
                connections = Connections.load(dir.resolve("connections.json"));
                var old = dev.vibecraft.config.PilotConfig.load(dir.resolve("config.json"));
                if (connections.adopt(old.provider, old.model)) LOGGER.info("Took over the AI setup of an earlier version");
                // Nothing was ever set up: a Claude Code on this computer works without any setup. Once removed, it stays removed.
                else if (FMLEnvironment.dist.isClient() && !java.nio.file.Files.exists(dir.resolve("connections.json")) && dev.vibecraft.ai.ClaudeCodeBackend.isInstalled()
                        && connections.adopt("claude-code", "opus")) LOGGER.info("Connected to the Claude Code on this computer");
            } catch (IOException e) { throw new java.io.UncheckedIOException(e); }
        }
        return connections;
    }

    /** Null while no world is running, or when the configuration could not be read. */
    public static PilotService service() { return service; }
}
