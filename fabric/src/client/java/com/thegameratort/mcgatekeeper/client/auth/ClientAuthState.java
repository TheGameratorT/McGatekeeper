package com.thegameratort.mcgatekeeper.client.auth;

public class ClientAuthState {

    private static boolean awaitingAdmin = false;
    private static long startMs = 0L;
    private static int timeoutSeconds = 0;

    /**
     * The answer to the current challenge, waiting for the server to ask for it. Held here
     * rather than in the client's own cookie map: that map is carried across transfers, and a
     * signature should not stay retrievable by whoever asks next.
     */
    private static volatile byte[] pendingResponse = null;

    /**
     * Whether this connection's challenge has already been answered. Answering one costs a
     * keypair generation and a write to the key store for any server public key not seen
     * before, and a server's signature proves only that it holds the key it claims — which
     * anyone can arrange. One answer per connection keeps a hostile server from growing the
     * player's key store, or churning their disk, by asking repeatedly.
     */
    private static volatile boolean challengeAnswered = false;

    public static boolean hasAnsweredChallenge() {
        return challengeAnswered;
    }

    public static void setPendingResponse(byte[] response) {
        pendingResponse = response;
        challengeAnswered = true;
    }

    /** Returns the pending answer and forgets it, or null if there is nothing to answer with. */
    public static byte[] takePendingResponse() {
        byte[] response = pendingResponse;
        pendingResponse = null;
        return response;
    }

    public static void setAwaitingAdmin(int timeoutSeconds) {
        awaitingAdmin = true;
        startMs = System.currentTimeMillis();
        ClientAuthState.timeoutSeconds = timeoutSeconds;
    }

    public static boolean isAwaitingAdmin() {
        return awaitingAdmin;
    }

    public static long getStartMs() {
        return startMs;
    }

    public static int getTimeoutSeconds() {
        return timeoutSeconds;
    }

    public static void clear() {
        awaitingAdmin = false;
        startMs = 0L;
        timeoutSeconds = 0;
        pendingResponse = null;
        challengeAnswered = false;
    }
}
