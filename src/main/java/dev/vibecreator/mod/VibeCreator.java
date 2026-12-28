package dev.vibecreator.mod;

import com.mojang.logging.LogUtils;
import dev.vibecreator.agent.PilotService;
import dev.vibecreator.command.ClaudeCommand;
import dev.vibecreator.game.GameTools;
import dev.vibecreator.item.SmashPayload;
import dev.vibecreator.item.Superman;
import dev.vibecreator.item.VibeCreatorGear;
import dev.vibecreator.ui.BuildPayload;
import dev.vibecreator.ui.ChatPayload;
import dev.vibecreator.ui.Selections;
import dev.vibecreator.ui.ClientHooks;
import dev.vibecreator.ui.SetupPayload;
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

@Mod(VibeCreator.MOD_ID)
public final class VibeCreator {
    public static final String MOD_ID = "vibecreator";
    public static final Logger LOGGER = LogUtils.getLogger();
    private static volatile PilotService service;

    public VibeCreator(IEventBus modBus) {
        modBus.addListener((RegisterPayloadHandlersEvent e) -> e.registrar("1").optional().playToClient(SetupPayload.TYPE, SetupPayload.CODEC, (p, ctx) -> ClientHooks.openSetup())
                .playToClient(BuildPayload.TYPE, BuildPayload.CODEC, (p, ctx) -> ClientHooks.receive(p))
                .playToClient(ChatPayload.TYPE, ChatPayload.CODEC, (p, ctx) -> ClientHooks.receive(p))
                .playToServer(SmashPayload.TYPE, SmashPayload.CODEC, (p, ctx) -> { if (ctx.player() instanceof net.minecraft.server.level.ServerPlayer player) Superman.smash(player, p); }));
        VibeCreatorGear.register(modBus);
        Superman.register();
        NeoForge.EVENT_BUS.addListener(GameTools::onJoin);
        NeoForge.EVENT_BUS.addListener(ClaudeCommand::register);
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e) -> {
            try { service = new PilotService(); }
            catch (IOException ex) { LOGGER.error("VibeCreator could not start", ex); }
        });
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> { if (service != null) service.shutdown(); service = null; Selections.reset(); });
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e) -> { if (service != null) service.tick(); });
        if (FMLEnvironment.dist.isClient()) ClientHooks.init(modBus);
    }

    /** Null while no world is running, or when the configuration could not be read. */
    public static PilotService service() { return service; }
}
