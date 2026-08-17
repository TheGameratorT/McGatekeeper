package com.thegameratort.mcgatekeeper.mixin;

import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.UUID;

@Mixin(ServerLoginPacketListenerImpl.class)
public abstract class ServerLoginPacketListenerImplMixin {

    // Vanilla calls disconnectAllPlayersWithProfile at login time, before we know whether
    // the new connection will authenticate. Suppress it here; AuthService handles
    // the kick once the auth outcome is known.
    @Redirect(method = "verifyLoginAndFinishConnectionSetup", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/players/PlayerList;disconnectAllPlayersWithProfile(Ljava/util/UUID;)Z"))
    private boolean gate_deferDuplicateDisconnect(PlayerList playerList, UUID uuid) {
        return false;
    }
}
