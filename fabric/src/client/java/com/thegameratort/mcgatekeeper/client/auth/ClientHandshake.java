package com.thegameratort.mcgatekeeper.client.auth;

import com.thegameratort.mcgatekeeper.core.auth.Ed25519Util;
import com.thegameratort.mcgatekeeper.core.protocol.GateProtocol;
import net.minecraft.client.network.ServerInfo;
import org.jetbrains.annotations.Nullable;

/**
 * The client half of the handshake: everything that happens between receiving a
 * {@code mcgatekeeper:challenge} cookie and having an answer ready for the server.
 *
 * <p>Kept out of the mixin so the mixin stays a thin adapter over vanilla's cookie plumbing.
 */
public final class ClientHandshake {

    private ClientHandshake() {}

    /**
     * Verifies the challenge and signs it with this player's keypair for that server,
     * generating one on first contact.
     *
     * <p>The server's signature over its own public key and the nonce is what makes a relay
     * attack detectable: a third party can replay the bytes but cannot sign them.
     *
     * @return the {@code mcgatekeeper:response} payload, or null if the challenge was
     *         malformed or the server's signature did not check out
     */
    public static byte @Nullable [] answerChallenge(byte[] payload, ClientKeyStore keyStore,
                                                    @Nullable ServerInfo serverInfo) {
        GateProtocol.Challenge challenge = GateProtocol.decodeChallenge(payload);
        if (challenge == null) return null;

        byte[] message = Ed25519Util.buildSignedMessage(challenge.serverPublicKey(), challenge.nonce());
        if (!Ed25519Util.verify(message, challenge.serverSignature(), challenge.serverPublicKey())) {
            return null;
        }

        byte[] clientPrivateKey = keyStore.getPrivateKey(challenge.serverPublicKey());
        byte[] clientPublicKey = keyStore.getPublicKey(challenge.serverPublicKey());
        byte[] signature = Ed25519Util.sign(message, clientPrivateKey);

        if (serverInfo != null) keyStore.updateAddress(challenge.serverPublicKey(), serverInfo.address);

        return GateProtocol.encodeResponse(clientPublicKey, signature);
    }
}
