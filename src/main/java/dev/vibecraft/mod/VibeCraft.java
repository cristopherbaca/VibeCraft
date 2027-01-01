package dev.vibecraft.mod;

import com.mojang.logging.LogUtils;
import dev.vibecraft.agent.PilotService;
import dev.vibecraft.ai.ClaudeCodeBackend;
import dev.vibecraft.ai.Connections;
import dev.vibecraft.command.ClaudeCommand;
import dev.vibecraft.config.ConfigDir;
import dev.vibecraft.config.PilotConfig;
import dev.vibecraft.game.CommandTools;
import dev.vibecraft.game.EntityBehaviors;
import dev.vibecraft.item.Abilities;
import dev.vibecraft.item.GearPolicy;
import dev.vibecraft.item.Navigator;
import dev.vibecraft.item.SmashPayload;
import dev.vibecraft.item.Superman;
import dev.vibecraft.item.VibeGear;
import dev.vibecraft.mcp.ExternalMcp;
import dev.vibecraft.runtime.ClientBridge;
import dev.vibecraft.runtime.GameEvents;
import dev.vibecraft.runtime.Mechanics;
import dev.vibecraft.ui.BuildPayload;
import dev.vibecraft.ui.ChatPayload;
import dev.vibecraft.ui.ClientHooks;
import dev.vibecraft.ui.Selections;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

@Mod(VibeCraft.MOD_ID)
public final class VibeCraft {
    public static final String MOD_ID = "vibecraft";
    public static final Logger LOGGER = LogUtils.getLogger();
    private static volatile PilotService service;
    private static Connections connections;

    public VibeCraft(IEventBus modBus) {
        modBus.addListener(VibeCraft::packets);
        VibeGear.register(modBus);
        Superman.register();
        NeoForge.EVENT_BUS.addListener(CommandTools::onJoin);
        NeoForge.EVENT_BUS.addListener(EntityBehaviors::onJoin);
        GameEvents.listen();
        Mechanics.listen();
        NeoForge.EVENT_BUS.addListener(ClaudeCommand::register);
        NeoForge.EVENT_BUS.addListener(VibeCraft::worldStarted);
        NeoForge.EVENT_BUS.addListener(VibeCraft::worldStopping);
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e) -> { if (service != null) service.tick(); });
        if (FMLEnvironment.dist.isClient()) ClientHooks.init(modBus);
    }

    private static void packets(RegisterPayloadHandlersEvent e) {
        e.registrar("1").optional()
                .playToClient(BuildPayload.TYPE, BuildPayload.CODEC, (p, ctx) -> ClientHooks.receive(p))
                .playToClient(ChatPayload.TYPE, ChatPayload.CODEC, (p, ctx) -> ClientHooks.receive(p))
                .playToClient(ClientBridge.Request.TYPE, ClientBridge.Request.CODEC, (p, ctx) -> ClientHooks.receive(p))
                .playToServer(ClientBridge.Reply.TYPE, ClientBridge.Reply.CODEC, (p, ctx) -> ClientBridge.receive(ctx.player(), p))
                .playToServer(Abilities.Change.TYPE, Abilities.Change.CODEC, (p, ctx) -> Abilities.change(ctx.player(), p))
                .playToServer(Navigator.Action.TYPE, Navigator.Action.CODEC, (p, ctx) -> Navigator.act(ctx.player(), p))
                .playToServer(SmashPayload.TYPE, SmashPayload.CODEC, (p, ctx) -> { if (ctx.player() instanceof ServerPlayer player) Superman.smash(player, p); });
    }

    /** Whatever goes wrong here costs the AI, never the world. */
    private static void worldStarted(ServerStartedEvent e) {
        GearPolicy.load(FMLPaths.CONFIGDIR.get().resolve("vibecraft/equipment.json"));
        try {
            service = new PilotService(e.getServer());
            ExternalMcp.apply(e.getServer(), service, connections());
        } catch (IOException | UncheckedIOException ex) { LOGGER.error("VibeCraft could not start", ex); }
    }

    private static void worldStopping(ServerStoppingEvent e) {
        ExternalMcp.stop();
        if (service != null) service.shutdown();
        service = null;
        Selections.reset();
    }

    /** The AI connections. Available from the main menu too, unlike {@link #service()}. */
    public static synchronized Connections connections() {
        if (connections != null) return connections;
        try {
            Path dir = ConfigDir.open(FMLPaths.CONFIGDIR.get());
            Path file = dir.resolve("connections.json");
            Connections loaded = Connections.load(file);
            try { takeOver(loaded, dir, Files.exists(file)); }
            catch (IOException e) { LOGGER.error("An existing AI setup could not be taken over", e); } // setting one up by hand still works
            return connections = loaded;
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    private static void takeOver(Connections to, Path dir, boolean wasSetUp) throws IOException {
        PilotConfig old = PilotConfig.load(dir.resolve("config.json"));
        if (to.adopt(old.provider, old.model)) LOGGER.info("Took over the AI setup of an earlier version");
        // Nothing was ever set up: a Claude Code on this computer works without any setup. Once removed, it stays removed.
        else if (FMLEnvironment.dist.isClient() && !wasSetUp && ClaudeCodeBackend.isInstalled() && to.adopt("claude-code", "opus")) LOGGER.info("Connected to the Claude Code on this computer");
    }

    /** Null while no world is running, or when the configuration could not be read. */
    public static PilotService service() { return service; }
}
