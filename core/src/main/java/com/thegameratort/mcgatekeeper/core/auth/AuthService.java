package com.thegameratort.mcgatekeeper.core.auth;

import com.thegameratort.mcgatekeeper.core.GateCore;
import com.thegameratort.mcgatekeeper.core.config.GateConfig;
import com.thegameratort.mcgatekeeper.core.platform.GateMessage;
import com.thegameratort.mcgatekeeper.core.platform.GatePlatform;
import com.thegameratort.mcgatekeeper.core.platform.GateSession;
import com.thegameratort.mcgatekeeper.core.protocol.GateProtocol;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * The two halves of the handshake, shared by every platform: issuing the challenge and
 * judging the response.
 */
public final class AuthService {

    private AuthService() {}

    /**
     * Registers a nonce for this session and sends the signed challenge. The session is in
     * {@link PendingAuthManager} before the packet goes out, so a fast response cannot
     * arrive before we are ready for it.
     */
    public static void sendChallenge(GateSession session) {
        // Pipelined with the challenge, so asking costs no extra round trip. The challenge is
        // public data — a server public key, a nonce and a signature over them — so there is
        // nothing lost by handing it to a client we have not vetted yet.
        session.requestClientVersion();

        byte[] nonce = PendingAuthManager.register(session);
        byte[] serverPublicKey = ServerIdentity.getPublicKey();
        byte[] message = Ed25519Util.buildSignedMessage(serverPublicKey, nonce);
        byte[] serverSignature = Ed25519Util.sign(message, ServerIdentity.getPrivateKey());
        session.sendChallenge(nonce, GateConfig.INSTANCE.authTimeoutSeconds, serverPublicKey, serverSignature);
    }

    /**
     * Refuses a session whose {@code mcgatekeeper:hello} reply says it cannot authenticate.
     *
     * <p>A good reply grants nothing — the signature check is still the only thing that opens
     * the gate. This exists so that a client which could never pass it is told <i>why</i>,
     * naming the version to install, instead of silently timing out on a challenge it cannot
     * read.
     */
    public static void handleClientVersion(GateSession session, byte[] helloPayload) {
        String refusal = checkClient(session.username(), helloPayload);
        if (refusal != null) session.disconnect(refusal);
    }

    /**
     * Judges a {@code mcgatekeeper:hello} reply.
     *
     * @return the message to refuse the connection with, or null to let it continue
     */
    public static @Nullable String checkClient(String username, byte[] helloPayload) {
        return switch (GateProtocol.checkHello(helloPayload)) {
            case SUPPORTED -> null;
            case ABSENT -> {
                GateCore.LOGGER.info("[McGatekeeper] Refused {}: client does not have the mod installed.", username);
                yield GateMessage.MOD_REQUIRED;
            }
            case OUTDATED -> {
                GateCore.LOGGER.info("[McGatekeeper] Refused {}: client mod is outdated (needs {} or newer).",
                    username, GateProtocol.MIN_CLIENT_VERSION);
                yield GateMessage.OUTDATED_CLIENT;
            }
            case SERVER_OUTDATED -> {
                GateCore.LOGGER.warn("[McGatekeeper] Refused {}: the client speaks a newer protocol than this "
                    + "server. Update the server side of McGatekeeper.", username);
                yield GateMessage.SERVER_OUTDATED;
            }
        };
    }

    /**
     * Decodes a raw {@code mcgatekeeper:response} payload and judges it. Both platforms hand
     * their cookie bytes straight to this, so a malformed answer is treated identically.
     */
    public static void handleResponse(GatePlatform platform, GateSession session, byte[] rawResponse) {
        GateProtocol.Response response = GateProtocol.decodeResponse(rawResponse);
        if (response == null) {
            GateCore.LOGGER.warn("[McGatekeeper] Malformed response from {} ({} bytes); refusing.",
                session.username(), rawResponse == null ? 0 : rawResponse.length);
            session.disconnect(GateMessage.NOT_AUTHORIZED);
            return;
        }
        handleResponse(platform, session, response.publicKey(), response.signature());
    }

    /**
     * Verifies a client's response and either releases it, parks it on the awaiting-admin
     * screen, or kicks it.
     */
    public static void handleResponse(GatePlatform platform, GateSession session,
                                      byte[] clientPublicKey, byte[] signature) {
        PendingAuthManager.Entry entry = PendingAuthManager.get(session);
        if (entry == null || entry.pendingPublicKey != null) return;

        UUID uuid = session.uuid();
        String username = session.username();

        String submittedKeyB64 = Ed25519Util.encodeKey(clientPublicKey);
        byte[] message = Ed25519Util.buildSignedMessage(ServerIdentity.getPublicKey(), entry.nonce);

        boolean authenticated = false;
        List<KeyStore.KeyEntry> storedKeys = GateCore.KEY_STORE.getKeys(uuid);
        for (KeyStore.KeyEntry stored : storedKeys) {
            if (stored.publicKey().equals(submittedKeyB64)
                && Ed25519Util.verify(message, signature, clientPublicKey)) {
                authenticated = true;
                break;
            }
        }

        if (authenticated) {
            // Lock the UUID before completing: there's a window between the entry leaving
            // `pending` (in complete) and the player actually reaching the play state, and a
            // sibling unknown-key response arriving in that window must not be parked on the
            // waiting screen. Cleared once the player joins.
            PendingAuthManager.markInTransition(uuid);
            // Authorized takeover: kick any other pending session for this UUID
            // (including a session currently awaiting admin approval — they're already trusted)
            // and any in-play duplicate session.
            PendingAuthManager.disconnectOthers(uuid, session, GateMessage.NEW_CONNECTION);
            platform.disconnectDuplicateLogins(uuid);
            PendingAuthManager.complete(session);
            GateCore.LOGGER.info("[McGatekeeper] {} authenticated.", username);
            return;
        }

        // Reject the new connection if an authenticated session is already in play
        // or transitioning to play.
        if (platform.isPlayerInPlay(uuid)) {
            session.disconnect(GateMessage.SESSION_ALREADY_ACTIVE);
            return;
        }

        // Unknown key: try to claim the awaiting-admin slot for this UUID.
        // Any other in-flight session for the same UUID — whether already awaiting
        // admin or still mid-handshake — blocks this transition. A concurrent
        // sibling might authenticate at any moment, so park no one on the waiting
        // screen needlessly.
        if (!PendingAuthManager.tryAwaitAdmin(session, submittedKeyB64)) {
            session.disconnect(GateMessage.SESSION_ALREADY_ACTIVE);
            GateCore.LOGGER.warn("[McGatekeeper] Rejected concurrent unauthorized attempt for {}.", username);
            return;
        }

        session.sendAwaitingAdmin(GateConfig.INSTANCE.authTimeoutSeconds);
        GateCore.LOGGER.info("[McGatekeeper] {} connected with an unregistered key; an admin can run /gate allow.", username);
    }
}
