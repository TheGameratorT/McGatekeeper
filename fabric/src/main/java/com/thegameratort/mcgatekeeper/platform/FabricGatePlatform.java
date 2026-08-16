package com.thegameratort.mcgatekeeper.platform;

import com.thegameratort.mcgatekeeper.core.platform.GatePlatform;
import net.minecraft.server.MinecraftServer;

import java.util.UUID;

public record FabricGatePlatform(MinecraftServer server) implements GatePlatform {

    @Override
    public boolean isPlayerInPlay(UUID uuid) {
        return server.getPlayerManager().getPlayer(uuid) != null;
    }

    @Override
    public void disconnectDuplicateLogins(UUID uuid) {
        server.getPlayerManager().disconnectDuplicateLogins(uuid);
    }
}
