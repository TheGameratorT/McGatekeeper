package com.thegameratort.mcgatekeeper.mixin;

import com.thegameratort.mcgatekeeper.core.auth.AuthService;
import com.thegameratort.mcgatekeeper.core.protocol.GateProtocol;
import com.thegameratort.mcgatekeeper.platform.FabricGatePlatform;
import com.thegameratort.mcgatekeeper.platform.FabricGateSession;
import net.minecraft.network.packet.c2s.common.CookieResponseC2SPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerCommonNetworkHandler;
import net.minecraft.server.network.ServerConfigurationNetworkHandler;
import net.minecraft.util.Identifier;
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
 * <p>The handler for them lives on {@code ServerCommonNetworkHandler} rather than the
 * configuration subclass, so the target has to be the common class with a phase check inside.
 * Vanilla's implementation disconnects on <i>any</i> cookie response, so ours must be
 * cancelled before it gets there.
 */
@Mixin(ServerCommonNetworkHandler.class)
public abstract class ServerCommonNetworkHandlerMixin {

    @Shadow @Final protected MinecraftServer server;

    @Inject(method = "onCookieResponse", at = @At("HEAD"), cancellable = true)
    private void gate_onCookieResponse(CookieResponseC2SPacket packet, CallbackInfo ci) {
        if (!((Object) this instanceof ServerConfigurationNetworkHandler handler)) return;

        Identifier key = packet.key();
        boolean isResponse = key.equals(Identifier.of(GateProtocol.NAMESPACE, GateProtocol.RESPONSE_PATH));
        boolean isHello = key.equals(Identifier.of(GateProtocol.NAMESPACE, GateProtocol.HELLO_PATH));
        if (!isResponse && !isHello) return;
        ci.cancel();

        FabricGateSession session = FabricGateSession.get(handler);
        if (session == null) return;

        // Cookie responses are handled on the network thread, and judging one reaches for
        // state vanilla only ever touches on the server thread: the player list, when an
        // authenticated newcomer kicks a duplicate, and the configuration task queue when the
        // gate opens. Vanilla guards its own configuration packets the same way — see the
        // forceMainThread calls in ServerConfigurationNetworkHandler#onReady and
        // #onSelectKnownPacks. Refusing from here also closes the channel inline, which leaves
        // ServerNetworkIo's unguarded handleDisconnection() to fire a second time and warn.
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
