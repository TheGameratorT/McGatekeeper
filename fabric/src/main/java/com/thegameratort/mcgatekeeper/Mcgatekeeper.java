package com.thegameratort.mcgatekeeper;

import com.thegameratort.mcgatekeeper.core.GateCore;
import com.thegameratort.mcgatekeeper.core.auth.PendingAuthManager;
import com.thegameratort.mcgatekeeper.core.auth.ServerIdentity;
import com.thegameratort.mcgatekeeper.command.GateCommand;
import com.thegameratort.mcgatekeeper.network.GateConfigurationTask;
import com.thegameratort.mcgatekeeper.platform.FabricGateSession;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.FabricServerConfigurationPacketListenerImpl;
import net.fabricmc.fabric.api.networking.v1.ServerConfigurationConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Path;

public class Mcgatekeeper implements ModInitializer {

    @Override
    public void onInitialize() {
        Path configDir = FabricLoader.getInstance().getConfigDir().resolve("mcgatekeeper");
        GateCore.load(configDir);

        ServerLifecycleEvents.SERVER_STARTING.register(server -> ServerIdentity.load(configDir));

        // Add the auth task when a player enters the configuration phase. Whether the client
        // has the mod is settled inside the handshake itself — it is asked for its protocol
        // version alongside the challenge — so there is nothing to check here.
        ServerConfigurationConnectionEvents.CONFIGURE.register((handler, server) -> {
            if (!server.isDedicatedServer()) return;
            ((FabricServerConfigurationPacketListenerImpl) handler).addTask(new GateConfigurationTask(handler));
        });

        // Clean up if the player disconnects during configuration
        ServerConfigurationConnectionEvents.DISCONNECT.register((handler, server) -> {
            FabricGateSession session = FabricGateSession.get(handler);
            if (session != null) {
                PendingAuthManager.remove(session);
                FabricGateSession.forget(handler);
            }
        });

        // Clear the in-transition marker once the authenticated player actually reaches play.
        // From this point on, PlayerList#getPlayer takes over as the UUID-occupied check.
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
            PendingAuthManager.clearInTransition(handler.player.getUUID()));

        // Signed responses arrive as cookies, handled by ServerCommonPacketListenerImplMixin.

        // Register /gate commands
        CommandRegistrationCallback.EVENT.register(GateCommand::register);

        // Tick pending auth to kick timed-out players
        ServerTickEvents.END_SERVER_TICK.register(server -> PendingAuthManager.tick());
    }
}
