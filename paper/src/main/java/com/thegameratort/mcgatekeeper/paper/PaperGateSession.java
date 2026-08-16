package com.thegameratort.mcgatekeeper.paper;

import com.thegameratort.mcgatekeeper.core.auth.AuthService;
import com.thegameratort.mcgatekeeper.core.platform.GateMessage;
import com.thegameratort.mcgatekeeper.core.platform.GateSession;
import com.thegameratort.mcgatekeeper.core.protocol.GateProtocol;
import io.papermc.paper.connection.PlayerConfigurationConnection;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.plugin.Plugin;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A connection held in Paper's configuration phase.
 *
 * <p>Paper's hold point is {@code AsyncPlayerConnectionConfigureEvent}: the player stays in
 * configuration for exactly as long as the event handler takes to return. So the handler
 * parks on {@link #awaitDecision}, and everything that decides this player's fate —
 * a verified response, {@code /gate allow}, a timeout — resolves {@link #gate}.
 *
 * <p>The handshake rides on vanilla cookies, which need no channel registration and are only
 * exchanged with a server that asks — so nothing about this mod is disclosed to servers that
 * do not use it. Cookie traffic stays on the main thread, matching the rest of Paper's
 * connection API, so {@link #runOnMain} hops there when called from the parked configuration
 * thread.
 */
public final class PaperGateSession implements GateSession {

    private static final Map<PlayerConfigurationConnection, PaperGateSession> SESSIONS = new ConcurrentHashMap<>();

    /** How often to re-check liveness while parked. */
    private static final long POLL_MILLIS = 200L;

    private final Plugin plugin;
    private final PlayerConfigurationConnection connection;
    private final UUID uuid;
    private final String username;

    /** Completes true when the player is let in, false when they are turned away. */
    private final CompletableFuture<Boolean> gate = new CompletableFuture<>();
    private final AtomicBoolean decided = new AtomicBoolean();

    private PaperGateSession(Plugin plugin, PlayerConfigurationConnection connection, UUID uuid, String username) {
        this.plugin = plugin;
        this.connection = connection;
        this.uuid = uuid;
        this.username = username;
    }

    public static PaperGateSession create(Plugin plugin, PlayerConfigurationConnection connection,
                                          UUID uuid, String username) {
        PaperGateSession session = new PaperGateSession(plugin, connection, uuid, username);
        SESSIONS.put(connection, session);
        return session;
    }

    /** The live session for a connection, or null once it has been resolved. */
    public static PaperGateSession get(PlayerConfigurationConnection connection) {
        return SESSIONS.get(connection);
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
        return connection.isConnected();
    }

    @Override
    public void requestClientVersion() {
        runOnMain(() -> {
            if (!connection.isConnected()) return;
            connection.retrieveCookie(cookie(GateProtocol.HELLO_PATH))
                .thenAccept(payload -> runOnMain(() -> AuthService.handleClientVersion(this, payload)));
        });
    }

    @Override
    public void sendChallenge(byte[] nonce, int timeoutSeconds, byte[] serverPublicKey, byte[] serverSignature) {
        runOnMain(() -> {
            if (!connection.isConnected()) return;
            connection.storeCookie(cookie(GateProtocol.CHALLENGE_PATH),
                GateProtocol.encodeChallenge(nonce, timeoutSeconds, serverPublicKey, serverSignature));
            // Asked for in the same breath as the challenge, so the exchange costs one round
            // trip. A client that cannot answer sends back null, which the shared code refuses.
            connection.retrieveCookie(cookie(GateProtocol.RESPONSE_PATH))
                .thenAccept(payload -> runOnMain(() ->
                    AuthService.handleResponse(new PaperGatePlatform(), this, payload)));
        });
    }

    @Override
    public void sendAwaitingAdmin(int timeoutSeconds) {
        runOnMain(() -> {
            if (connection.isConnected()) {
                connection.storeCookie(cookie(GateProtocol.AWAITING_ADMIN_PATH),
                    GateProtocol.encodeAwaitingAdmin(timeoutSeconds));
            }
        });
    }

    private static NamespacedKey cookie(String path) {
        return new NamespacedKey(GateProtocol.NAMESPACE, path);
    }

    @Override
    public void disconnect(GateMessage reason) {
        disconnect(Component.translatable(reason.key(), reason.fallback()));
    }

    @Override
    public void disconnect(String reason) {
        disconnect(Component.text(reason));
    }

    public void disconnect(Component reason) {
        if (!decided.compareAndSet(false, true)) return;
        try {
            // Kick before waking the parked handler, so the connection is already closed by
            // the time the configuration task finishes and tries to move the player onward.
            connection.disconnect(reason);
        } finally {
            gate.complete(false);
        }
    }

    @Override
    public void release() {
        if (decided.compareAndSet(false, true)) gate.complete(true);
    }

    /** Gives up on a connection that has already gone away. No kick to send. */
    public void abort() {
        if (decided.compareAndSet(false, true)) gate.complete(false);
    }

    public boolean isDecided() {
        return decided.get();
    }

    /**
     * Blocks the configuration thread — and with it the player — until this session is
     * resolved, the client vanishes, or {@code timeoutMillis} elapses.
     *
     * @return true if the player earned their way in
     */
    public boolean awaitDecision(long timeoutMillis) {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        try {
            while (true) {
                try {
                    return gate.get(POLL_MILLIS, TimeUnit.MILLISECONDS);
                } catch (TimeoutException ignored) {
                    if (!isConnected()) {
                        abort();
                        return false;
                    }
                    if (System.nanoTime() - deadline >= 0) {
                        // Nothing resolved this session in time. Fail closed.
                        disconnect(GateMessage.NOT_AUTHORIZED);
                        return false;
                    }
                }
            }
        } catch (InterruptedException | ExecutionException e) {
            // The connection may well still be alive, so turn it away rather than abort:
            // whoever is waiting must not be let through just because we stopped waiting.
            disconnect(GateMessage.NOT_AUTHORIZED);
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return false;
        } finally {
            SESSIONS.remove(connection, this);
        }
    }

    private void runOnMain(Runnable action) {
        if (Bukkit.isPrimaryThread()) {
            action.run();
        } else {
            Bukkit.getScheduler().runTask(plugin, action);
        }
    }
}
