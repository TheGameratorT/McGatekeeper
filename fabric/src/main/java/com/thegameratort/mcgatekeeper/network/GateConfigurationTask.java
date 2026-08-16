package com.thegameratort.mcgatekeeper.network;

import com.mojang.authlib.GameProfile;
import com.thegameratort.mcgatekeeper.core.auth.AuthService;
import com.thegameratort.mcgatekeeper.mixin.ServerConfigurationNetworkHandlerAccessor;
import com.thegameratort.mcgatekeeper.platform.FabricGateSession;
import net.minecraft.network.packet.Packet;
import net.minecraft.server.network.ServerConfigurationNetworkHandler;
import net.minecraft.server.network.ServerPlayerConfigurationTask;

import java.util.function.Consumer;

public class GateConfigurationTask implements ServerPlayerConfigurationTask {

    public static final Key KEY = new Key("mcgatekeeper:auth");

    private final ServerConfigurationNetworkHandler handler;

    public GateConfigurationTask(ServerConfigurationNetworkHandler handler) {
        this.handler = handler;
    }

    @Override
    public void sendPacket(Consumer<Packet<?>> sender) {
        GameProfile profile = ((ServerConfigurationNetworkHandlerAccessor) handler).mcgatekeeper_getProfile();
        // The session sends its cookies straight through the handler rather than the task's
        // own consumer; both end up on the same connection, and going through the session
        // keeps the protocol in one place for every platform.
        AuthService.sendChallenge(FabricGateSession.create(handler, profile.id(), profile.name()));
    }

    @Override
    public Key getKey() {
        return KEY;
    }
}
