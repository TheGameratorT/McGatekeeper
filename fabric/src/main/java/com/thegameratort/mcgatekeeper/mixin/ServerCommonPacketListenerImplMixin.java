package com.thegameratort.mcgatekeeper.mixin;

import com.thegameratort.mcgatekeeper.core.auth.AuthService;
import com.thegameratort.mcgatekeeper.core.protocol.GateProtocol;
import com.thegameratort.mcgatekeeper.platform.FabricGatePlatform;
import com.thegameratort.mcgatekeeper.platform.FabricGateSession;
import net.minecraft.network.protocol.cookie.ServerboundCookieResponsePacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Receives the client's cookie replies during the configuration phase: its protocol version
 * and its answer to the challenge.
 *
 * <p>The handler for them lives on {@code ServerCommonPacketListenerImpl} rather than the
 * configuration subclass, so the target has to be the common class with a phase check inside.
 * Vanilla's implementation disconnects on <i>any</i> cookie response, so ours must be
 * cancelled before it gets there.
 */
@Mixin(ServerCommonPacketListenerImpl.class)
public abstract class ServerCommonPacketListenerImplMixin {

    @Shadow @Final protected MinecraftServer server;

    @Inject(method = "handleCookieResponse", at = @At("HEAD"), cancellable = true)
    private void gate_onCookieResponse(ServerboundCookieResponsePacket packet, CallbackInfo ci) {
        if (!((Object) this instanceof ServerConfigurationPacketListenerImpl handler)) return;

        Identifier key = packet.key();
        boolean isResponse = key.equals(Identifier.fromNamespaceAndPath(GateProtocol.NAMESPACE, GateProtocol.RESPONSE_PATH));
        boolean isHello = key.equals(Identifier.fromNamespaceAndPath(GateProtocol.NAMESPACE, GateProtocol.HELLO_PATH));
        if (!isResponse && !isHello) return;
        ci.cancel();

        FabricGateSession session = FabricGateSession.get(handler);
        if (session == null) return;

        // Cookie responses are handled on the network thread, and judging one reaches for
        // state vanilla only ever touches on the server thread: the player list, when an
        // authenticated newcomer kicks a duplicate, and the configuration task queue when the
        // gate opens. Vanilla guards its own configuration packets the same way — see the
        // ensureRunningOnSameThread calls in
        // ServerConfigurationPacketListenerImpl#handleConfigurationFinished and
        // #handleSelectKnownPacks. Refusing from here also closes the channel inline, which
        // leaves ServerConnectionListener's unguarded handleDisconnection() to fire a second
        // time and warn.
        byte[] payload = packet.payload();
        this.server.execute(() -> {
            if (isHello) {
                AuthService.handleClientVersion(session, payload);
            } else {
                AuthService.handleResponse(new FabricGatePlatform(this.server), session, payload);
            }
        });
    }
}
