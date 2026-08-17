package com.thegameratort.mcgatekeeper.core.platform;

import java.util.UUID;

/**
 * One connection being held at the gate, as seen by the shared code.
 *
 * <p>Implementations wrap whatever the platform uses to represent a player stuck in the
 * configuration phase — a {@code ServerConfigurationPacketListenerImpl} on Fabric, a
 * {@code PlayerConfigurationConnection} on Paper. Sessions are used as map keys, so
 * implementations must keep identity semantics (one instance per connection, no
 * {@code equals}/{@code hashCode} overrides).
 */
public interface GateSession {

    /** The UUID the connection logged in with. Offline-mode UUIDs are derived from the name. */
    UUID uuid();

    /** The username the connection logged in with. */
    String username();

    /** Whether the underlying connection is still open. */
    boolean isConnected();

    /**
     * Asks the client which protocol version it speaks, by requesting the
     * {@code mcgatekeeper:hello} cookie. Sent alongside the challenge rather than during
     * login: the login phase negotiates compression and hands over to configuration in the
     * same window, and a cookie reply arriving mid-flip desynchronises the connection.
     * Implementations route the answer to
     * {@link com.thegameratort.mcgatekeeper.core.auth.AuthService#handleClientVersion}.
     */
    void requestClientVersion();

    /**
     * Issues the signed challenge that the client must answer to get in: stores the
     * {@code mcgatekeeper:challenge} cookie and asks for {@code mcgatekeeper:response} back.
     * Both go out together, so the whole exchange costs one round trip. Implementations route
     * the answer to {@link com.thegameratort.mcgatekeeper.core.auth.AuthService#handleResponse}.
     */
    void sendChallenge(byte[] nonce, int timeoutSeconds, byte[] serverPublicKey, byte[] serverSignature);

    /** Tells the client to show the "waiting for admin authorization" screen. */
    void sendAwaitingAdmin(int timeoutSeconds);

    /** Kicks the connection. Must be safe to call more than once. */
    void disconnect(GateMessage reason);

    /**
     * Kicks with a plain literal reason, for the messages a client cannot be expected to
     * translate — see the literals on {@link GateMessage}. Must be safe to call more than once.
     */
    void disconnect(String reason);

    /**
     * Releases the connection out of the configuration phase and into the world.
     * Must be safe to call more than once.
     */
    void release();
}
