package dev.vibebuilding.mod;

import com.mojang.logging.LogUtils;
import dev.vibebuilding.agent.PilotService;
import dev.vibebuilding.command.ClaudeCommand;
import dev.vibebuilding.item.VibecodedGear;
import dev.vibebuilding.ui.BuildPayload;
import dev.vibebuilding.ui.ChatPayload;
import dev.vibebuilding.ui.Selections;
import dev.vibebuilding.ui.ClientHooks;
import dev.vibebuilding.ui.SetupPayload;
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

@Mod(VibeBuilding.MOD_ID)
public final class VibeBuilding {
    public static final String MOD_ID = "vibebuilding";
    public static final Logger LOGGER = LogUtils.getLogger();
    private static volatile PilotService service;

    public VibeBuilding(IEventBus modBus) {
        modBus.addListener((RegisterPayloadHandlersEvent e) -> e.registrar("1").optional().playToClient(SetupPayload.TYPE, SetupPayload.CODEC, (p, ctx) -> ClientHooks.openSetup())
                .playToClient(BuildPayload.TYPE, BuildPayload.CODEC, (p, ctx) -> ClientHooks.receive(p))
                .playToClient(ChatPayload.TYPE, ChatPayload.CODEC, (p, ctx) -> ClientHooks.receive(p)));
        VibecodedGear.register(modBus);
        NeoForge.EVENT_BUS.addListener(ClaudeCommand::register);
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e) -> {
            try { service = new PilotService(); }
            catch (IOException ex) { LOGGER.error("VibeBuilding could not start", ex); }
        });
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> { if (service != null) service.shutdown(); service = null; Selections.reset(); });
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e) -> { if (service != null) service.tick(); });
        if (FMLEnvironment.dist.isClient()) ClientHooks.init(modBus);
    }

    /** Null while no world is running, or when the configuration could not be read. */
    public static PilotService service() { return service; }
}
