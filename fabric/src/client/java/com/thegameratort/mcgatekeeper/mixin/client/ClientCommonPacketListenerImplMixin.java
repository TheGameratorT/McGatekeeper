package com.thegameratort.mcgatekeeper.mixin.client;

import com.thegameratort.mcgatekeeper.client.McgatekeeperClient;
import com.thegameratort.mcgatekeeper.client.auth.ClientAuthState;
import com.thegameratort.mcgatekeeper.client.auth.ClientHandshake;
import com.thegameratort.mcgatekeeper.core.protocol.GateProtocol;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ClientConfigurationPacketListenerImpl;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ClientboundStoreCookiePacket;
import net.minecraft.network.protocol.cookie.ClientboundCookieRequestPacket;
import net.minecraft.network.protocol.cookie.ServerboundCookieResponsePacket;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The client side of the handshake, which rides on vanilla cookies during the configuration
 * phase.
 *
 * <p>Both injections cancel before vanilla runs, which does two things: our cookies never
 * enter the client's cookie map (it is carried across server transfers, and a stored signature
 * should not be handed to whoever asks next), and the packet is handled once, here on the
 * network thread, rather than being bounced to the main thread by
 * {@code ensureRunningOnSameThread}. That is the same thread the old channel-based handler ran
 * on.
 *
 * <p>Both are also limited to the configuration phase and to one challenge per connection —
 * see {@link #gate_isConfiguring()} and {@link ClientAuthState#hasAnsweredChallenge()}.
 */
@Mixin(ClientCommonPacketListenerImpl.class)
public abstract class ClientCommonPacketListenerImplMixin {

    @Shadow @Final protected Connection connection;
    @Shadow @Final protected Minecraft minecraft;

    @Inject(method = "handleStoreCookie", at = @At("HEAD"), cancellable = true)
    private void gate_onStoreCookie(ClientboundStoreCookiePacket packet, CallbackInfo ci) {
        if (!gate_isConfiguring()) return;
        Identifier key = packet.key();

        if (key.equals(gate_cookie(GateProtocol.CHALLENGE_PATH))) {
            ci.cancel();
            // One answer per connection: see ClientAuthState#hasAnsweredChallenge.
            if (ClientAuthState.hasAnsweredChallenge()) return;

            byte[] response = ClientHandshake.answerChallenge(
                packet.payload(),
                McgatekeeperClient.KEY_STORE,
                ((ClientCommonPacketListenerImplAccessor) this).mcgatekeeper_getServerData());

            if (response == null) {
                this.minecraft.execute(() -> this.connection.disconnect(Component.literal("Server signature invalid.")));
                return;
            }
            ClientAuthState.setPendingResponse(response);
        } else if (key.equals(gate_cookie(GateProtocol.AWAITING_ADMIN_PATH))) {
            ci.cancel();
            int timeoutSeconds = GateProtocol.decodeAwaitingAdmin(packet.payload());
            if (timeoutSeconds >= 0) {
                this.minecraft.execute(() -> ClientAuthState.setAwaitingAdmin(timeoutSeconds));
            }
        }
    }

    @Inject(method = "handleRequestCookie", at = @At("HEAD"), cancellable = true)
    private void gate_onCookieRequest(ClientboundCookieRequestPacket packet, CallbackInfo ci) {
        if (!gate_isConfiguring()) return;
        Identifier key = packet.key();

        if (key.equals(gate_cookie(GateProtocol.HELLO_PATH))) {
            ci.cancel();
            this.connection.send(new ServerboundCookieResponsePacket(key, GateProtocol.encodeHello()));
        } else if (key.equals(gate_cookie(GateProtocol.RESPONSE_PATH))) {
            ci.cancel();
            // A null payload when nothing is pending: the server treats that as a failed
            // handshake and turns the connection away, which is the right outcome for a
            // request we cannot answer.
            this.connection.send(new ServerboundCookieResponsePacket(key, ClientAuthState.takePendingResponse()));
        }
    }

    /**
     * The gate only exists during configuration, so nothing here answers outside it. The
     * handler these injections live on is also the play-phase one, and a mod that keeps
     * answering after the exchange is finished is surface with no purpose. It is not a privacy
     * measure — a server that wants to know whether this mod is installed can simply ask
     * during configuration, which is the phase it must ask in to gate anyone anyway.
     */
    private boolean gate_isConfiguring() {
        return (Object) this instanceof ClientConfigurationPacketListenerImpl;
    }

    private static Identifier gate_cookie(String path) {
        return Identifier.fromNamespaceAndPath(GateProtocol.NAMESPACE, path);
    }
}
