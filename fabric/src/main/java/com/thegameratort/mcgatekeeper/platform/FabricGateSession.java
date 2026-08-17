package com.thegameratort.mcgatekeeper.platform;

import com.thegameratort.mcgatekeeper.core.platform.GateMessage;
import com.thegameratort.mcgatekeeper.core.platform.GateSession;
import com.thegameratort.mcgatekeeper.core.protocol.GateProtocol;
import com.thegameratort.mcgatekeeper.network.GateConfigurationTask;
import net.fabricmc.fabric.api.networking.v1.FabricServerConfigurationPacketListenerImpl;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ClientboundStoreCookiePacket;
import net.minecraft.network.protocol.cookie.ClientboundCookieRequestPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A connection held in Fabric's configuration phase. Releasing it completes
 * {@link GateConfigurationTask}, which is what lets the player into the world.
 */
public final class FabricGateSession implements GateSession {

    private static final Map<ServerConfigurationPacketListenerImpl, FabricGateSession> SESSIONS = new ConcurrentHashMap<>();

    private final ServerConfigurationPacketListenerImpl handler;
    private final UUID uuid;
    private final String username;
    /** Set by whichever of release/disconnect gets there first; a session resolves once. */
    private final AtomicBoolean decided = new AtomicBoolean();

    private FabricGateSession(ServerConfigurationPacketListenerImpl handler, UUID uuid, String username) {
        this.handler = handler;
        this.uuid = uuid;
        this.username = username;
    }

    /** Creates the session for a handler entering configuration, replacing any stale one. */
    public static FabricGateSession create(ServerConfigurationPacketListenerImpl handler, UUID uuid, String username) {
        FabricGateSession session = new FabricGateSession(handler, uuid, username);
        SESSIONS.put(handler, session);
        return session;
    }

    /** The live session for a handler, or null once it has been released or dropped. */
    public static FabricGateSession get(ServerConfigurationPacketListenerImpl handler) {
        return SESSIONS.get(handler);
    }

    public static void forget(ServerConfigurationPacketListenerImpl handler) {
        SESSIONS.remove(handler);
    }

    @Override
    public UUID uuid() {
        return uuid;
    }

    @Override
    public String username() {
        return username;
    }

    @Override
    public boolean isConnected() {
        return handler.isAcceptingMessages();
    }

    @Override
    public void requestClientVersion() {
        handler.send(new ClientboundCookieRequestPacket(cookie(GateProtocol.HELLO_PATH)));
    }

    @Override
    public void sendChallenge(byte[] nonce, int timeoutSeconds, byte[] serverPublicKey, byte[] serverSignature) {
        storeCookie(GateProtocol.CHALLENGE_PATH,
            GateProtocol.encodeChallenge(nonce, timeoutSeconds, serverPublicKey, serverSignature));
        // Asked for in the same breath as the challenge, so the exchange costs one round trip.
        // The answer arrives at ServerCommonPacketListenerImplMixin.
        handler.send(new ClientboundCookieRequestPacket(cookie(GateProtocol.RESPONSE_PATH)));
    }

    @Override
    public void sendAwaitingAdmin(int timeoutSeconds) {
        storeCookie(GateProtocol.AWAITING_ADMIN_PATH, GateProtocol.encodeAwaitingAdmin(timeoutSeconds));
    }

    private void storeCookie(String path, byte[] payload) {
        handler.send(new ClientboundStoreCookiePacket(cookie(path), payload));
    }

    private static Identifier cookie(String path) {
        return Identifier.fromNamespaceAndPath(GateProtocol.NAMESPACE, path);
    }

    @Override
    public void disconnect(GateMessage reason) {
        disconnect(text(reason));
    }

    @Override
    public void disconnect(String reason) {
        disconnect(Component.literal(reason));
    }

    private void disconnect(Component reason) {
        // Vanilla's disconnect is not idempotent. The first call leaves the channel open long
        // enough for its own `submitAndJoin(connection::handleDisconnection)` to no-op; by the
        // second call netty has closed the channel, so that call performs the real
        // disconnection handling — and ServerConnectionListener's own unguarded
        // handleDisconnection() then finds it already done and warns "called twice". A refused
        // connection reaches here twice easily: a client with no mod answers null to both the
        // hello and the response cookie, and each answer is refused on its own merits.
        if (!decided.compareAndSet(false, true)) return;
        // Leave the map entry in place: the configuration DISCONNECT callback still has to
        // find this session to drop it out of PendingAuthManager.
        handler.disconnect(reason);
    }

    @Override
    public void release() {
        if (!decided.compareAndSet(false, true)) return;
        SESSIONS.remove(handler);
        ((FabricServerConfigurationPacketListenerImpl) handler).completeTask(GateConfigurationTask.TYPE);
    }

    public static Component text(GateMessage message) {
        return Component.translatableWithFallback(message.key(), message.fallback());
    }
}
