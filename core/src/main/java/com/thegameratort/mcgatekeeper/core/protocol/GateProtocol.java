package com.thegameratort.mcgatekeeper.core.protocol;

import java.nio.ByteBuffer;

/**
 * The wire format spoken between the server and the client mod. Every platform must produce
 * these exact bytes — the same client mod talks to the Fabric server mod and to the Paper
 * plugin, and all three read and write them through this class.
 *
 * <p>The protocol rides on vanilla <b>cookies</b> rather than plugin messaging channels.
 * Cookies carry arbitrary bytes in the login and configuration phases, need no channel
 * registration or announcement handshake, and are only ever exchanged with a server that asks
 * for them — so nothing is disclosed to servers that do not use McGatekeeper. Every exchange
 * below happens in the configuration phase; see the class docs on the two session
 * implementations for why nothing is sent during login.
 *
 * <p>Cookies are, unlike the custom payloads this protocol used to ride on, <b>persistent
 * client state</b>: vanilla files them in a map that survives a server transfer. A client
 * without the mod can therefore be handed a {@code mcgatekeeper:response} cookie by one server
 * and will hand those bytes straight back to the next server that asks for it. That gains an
 * attacker nothing only because the answer has to be a signature over a nonce this server drew
 * at random moments earlier — so the nonce staying per-session and unpredictable is what makes
 * pre-seeding pointless, and it must never become anything a caller can influence or reuse. A
 * client that <i>does</i> have the mod never files these cookies at all: its handlers cancel
 * before vanilla's map is touched.
 *
 * <pre>
 * mcgatekeeper:hello          (configuration, request S2C → reply C2S, 4 bytes)
 *    4  protocol version (big-endian int)
 *       a reply of null/absent means the client does not have the mod at all
 *
 * mcgatekeeper:challenge      (configuration, store S2C, 132 bytes)
 *   32  nonce
 *    4  timeoutSeconds (big-endian int)
 *   32  server public key
 *   64  server signature over (server public key || nonce)
 *
 * mcgatekeeper:response       (configuration, request S2C → reply C2S, 96 bytes)
 *   32  client public key
 *   64  client signature over (server public key || nonce)
 *
 * mcgatekeeper:awaiting_admin (configuration, store S2C, 4 bytes)
 *    4  timeoutSeconds (big-endian int)
 * </pre>
 */
public final class GateProtocol {

    public static final String NAMESPACE = "mcgatekeeper";

    /**
     * Bumped whenever the bytes above change. {@link #MIN_CLIENT_VERSION} is the human-readable
     * mod version that speaks this protocol, and the two are bumped together — it is what the
     * refusal messages tell the player to install, so it must never be left stale.
     */
    public static final int PROTOCOL_VERSION = 1;

    /** The mod version that speaks {@link #PROTOCOL_VERSION}, as shown to players. */
    public static final String MIN_CLIENT_VERSION = "1.0";

    public static final String HELLO_PATH = "hello";
    public static final String CHALLENGE_PATH = "challenge";
    public static final String RESPONSE_PATH = "response";
    public static final String AWAITING_ADMIN_PATH = "awaiting_admin";

    public static final String HELLO_COOKIE = NAMESPACE + ":" + HELLO_PATH;
    public static final String CHALLENGE_COOKIE = NAMESPACE + ":" + CHALLENGE_PATH;
    public static final String RESPONSE_COOKIE = NAMESPACE + ":" + RESPONSE_PATH;
    public static final String AWAITING_ADMIN_COOKIE = NAMESPACE + ":" + AWAITING_ADMIN_PATH;

    public static final int NONCE_LENGTH = 32;
    public static final int PUBLIC_KEY_LENGTH = 32;
    public static final int SIGNATURE_LENGTH = 64;

    public static final int HELLO_LENGTH = Integer.BYTES;
    public static final int CHALLENGE_LENGTH = NONCE_LENGTH + Integer.BYTES + PUBLIC_KEY_LENGTH + SIGNATURE_LENGTH;
    public static final int RESPONSE_LENGTH = PUBLIC_KEY_LENGTH + SIGNATURE_LENGTH;
    public static final int AWAITING_ADMIN_LENGTH = Integer.BYTES;

    private GateProtocol() {}

    /** What the reply to {@code mcgatekeeper:hello} says about the client. */
    public enum ClientStatus {
        /** No reply, or nothing that looks like one: the client does not have the mod. */
        ABSENT,
        /** The client speaks an older protocol than this server. */
        OUTDATED,
        /** The client speaks a newer protocol than this server; the server is the stale one. */
        SERVER_OUTDATED,
        /** The client speaks this exact protocol. */
        SUPPORTED
    }

    public static byte[] encodeHello() {
        return ByteBuffer.allocate(HELLO_LENGTH).putInt(PROTOCOL_VERSION).array();
    }

    /** Judges a {@code mcgatekeeper:hello} reply. A null or malformed payload means no mod. */
    public static ClientStatus checkHello(byte[] payload) {
        if (payload == null || payload.length != HELLO_LENGTH) return ClientStatus.ABSENT;
        int version = ByteBuffer.wrap(payload).getInt();
        if (version == PROTOCOL_VERSION) return ClientStatus.SUPPORTED;
        return version < PROTOCOL_VERSION ? ClientStatus.OUTDATED : ClientStatus.SERVER_OUTDATED;
    }

    public static byte[] encodeChallenge(byte[] nonce, int timeoutSeconds,
                                         byte[] serverPublicKey, byte[] serverSignature) {
        return ByteBuffer.allocate(CHALLENGE_LENGTH)
            .put(nonce)
            .putInt(timeoutSeconds)
            .put(serverPublicKey)
            .put(serverSignature)
            .array();
    }

    /** The four parts of a {@code mcgatekeeper:challenge} payload. */
    public record Challenge(byte[] nonce, int timeoutSeconds, byte[] serverPublicKey, byte[] serverSignature) {}

    /** Returns null if the payload is not exactly the shape a challenge must have. */
    public static Challenge decodeChallenge(byte[] payload) {
        if (payload == null || payload.length != CHALLENGE_LENGTH) return null;
        ByteBuffer buf = ByteBuffer.wrap(payload);
        byte[] nonce = new byte[NONCE_LENGTH];
        buf.get(nonce);
        int timeoutSeconds = buf.getInt();
        byte[] serverPublicKey = new byte[PUBLIC_KEY_LENGTH];
        buf.get(serverPublicKey);
        byte[] serverSignature = new byte[SIGNATURE_LENGTH];
        buf.get(serverSignature);
        return new Challenge(nonce, timeoutSeconds, serverPublicKey, serverSignature);
    }

    public static byte[] encodeResponse(byte[] publicKey, byte[] signature) {
        return ByteBuffer.allocate(RESPONSE_LENGTH).put(publicKey).put(signature).array();
    }

    /** The two halves of a {@code mcgatekeeper:response} payload. */
    public record Response(byte[] publicKey, byte[] signature) {}

    /** Returns null if the payload is not exactly the shape a response must have. */
    public static Response decodeResponse(byte[] payload) {
        if (payload == null || payload.length != RESPONSE_LENGTH) return null;
        byte[] publicKey = new byte[PUBLIC_KEY_LENGTH];
        byte[] signature = new byte[SIGNATURE_LENGTH];
        System.arraycopy(payload, 0, publicKey, 0, PUBLIC_KEY_LENGTH);
        System.arraycopy(payload, PUBLIC_KEY_LENGTH, signature, 0, SIGNATURE_LENGTH);
        return new Response(publicKey, signature);
    }

    public static byte[] encodeAwaitingAdmin(int timeoutSeconds) {
        return ByteBuffer.allocate(AWAITING_ADMIN_LENGTH).putInt(timeoutSeconds).array();
    }

    /** Returns -1 if the payload is not exactly the shape an awaiting-admin notice must have. */
    public static int decodeAwaitingAdmin(byte[] payload) {
        if (payload == null || payload.length != AWAITING_ADMIN_LENGTH) return -1;
        return ByteBuffer.wrap(payload).getInt();
    }
}
