package com.thegameratort.mcgatekeeper.network;

import com.mojang.authlib.GameProfile;
import com.thegameratort.mcgatekeeper.core.auth.AuthService;
import com.thegameratort.mcgatekeeper.mixin.ServerConfigurationPacketListenerImplAccessor;
import com.thegameratort.mcgatekeeper.platform.FabricGateSession;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;

import java.util.function.Consumer;

public class GateConfigurationTask implements ConfigurationTask {

    public static final Type TYPE = new Type("mcgatekeeper:auth");

    private final ServerConfigurationPacketListenerImpl handler;

    public GateConfigurationTask(ServerConfigurationPacketListenerImpl handler) {
        this.handler = handler;
    }

    @Override
    public void start(Consumer<Packet<?>> sender) {
        GameProfile profile = ((ServerConfigurationPacketListenerImplAccessor) handler).mcgatekeeper_getGameProfile();
        // The session sends its cookies straight through the handler rather than the task's
        // own consumer; both end up on the same connection, and going through the session
        // keeps the protocol in one place for every platform.
        AuthService.sendChallenge(FabricGateSession.create(handler, profile.id(), profile.name()));
    }

    @Override
    public Type type() {
        return TYPE;
    }
}
