package com.thegameratort.mcgatekeeper.core.auth;

import com.thegameratort.mcgatekeeper.core.config.GateConfig;
import com.thegameratort.mcgatekeeper.core.platform.GateMessage;
import com.thegameratort.mcgatekeeper.core.platform.GateSession;
import org.jetbrains.annotations.Nullable;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

public class PendingAuthManager {

    /**
     * One in-flight authentication. Keyed by session (not UUID) so that
     * multiple connections for the same UUID can coexist — only at response
     * time do we decide who wins.
     */
    public static final class Entry {
        public final UUID uuid;
        public final String username;
        public final GateSession session;
        public final byte[] nonce;
        public final long createdMs;
        /** Set once the client submits a response. Non-null means awaiting admin approval. */
        @Nullable public volatile String pendingPublicKey;

        Entry(GateSession session, byte[] nonce) {
            this.uuid = session.uuid();
            this.username = session.username();
            this.session = session;
            this.nonce = nonce;
            this.createdMs = System.currentTimeMillis();
        }
    }

    private static final ConcurrentMap<GateSession, Entry> pending = new ConcurrentHashMap<>();
    /**
     * UUIDs that have authenticated but haven't yet appeared in the player list, mapped to the
     * session carrying out the handoff. Closes the race where a sibling unknown-key response
     * arrives between {@link #complete} and the platform's join callback.
     *
     * <p>The session is kept rather than a timestamp because the handoff has no time bound:
     * releasing a player only starts the rest of the configuration phase, and vanilla still
     * has to sync registries, possibly ship a resource pack the client downloads, and wait for
     * the client's ready packet before the join callback fires. On a server with a large pack
     * that is minutes, so any timer short enough to be useful would expire marks that are
     * still doing their job. What does bound it is the socket: a connection that dies mid
     * handoff will never produce a join callback, and {@link #isInTransition} treats that as
     * the mark being over. Without it the mark would outlive the connection with nothing left
     * to clear it — and a stale mark is not inert, it blocks the awaiting-admin screen for
     * that UUID on both platforms and makes Paper's {@code onValidateLogin} refuse every later
     * login for the account until the server restarts.
     */
    private static final ConcurrentMap<UUID, GateSession> inTransition = new ConcurrentHashMap<>();
    private static final SecureRandom RNG = new SecureRandom();
    private static final Object LOCK = new Object();

    public static byte[] register(GateSession session) {
        byte[] nonce = new byte[32];
        RNG.nextBytes(nonce);
        pending.put(session, new Entry(session, nonce));
        return nonce;
    }

    public static @Nullable Entry get(GateSession session) {
        return pending.get(session);
    }

    /**
     * Atomically transition this entry to the awaiting-admin state, unless
     * any other entry with the same UUID is already in flight. A concurrent
     * sibling might still authenticate, so the unauthorized newcomer must
     * not be parked on the waiting screen — it's rejected outright.
     *
     * @return true if this entry now holds the awaiting-admin slot.
     */
    public static boolean tryAwaitAdmin(GateSession session, String publicKey) {
        synchronized (LOCK) {
            Entry self = pending.get(session);
            if (self == null || self.pendingPublicKey != null) return false;
            if (isInTransition(self.uuid)) return false;
            for (Entry other : pending.values()) {
                if (other != self && other.uuid.equals(self.uuid)) {
                    return false;
                }
            }
            self.pendingPublicKey = publicKey;
            return true;
        }
    }

    /** Mark a session's UUID as authenticated and transitioning to play; cleared once it joins. */
    public static void markInTransition(GateSession session) {
        inTransition.put(session.uuid(), session);
    }

    public static void clearInTransition(UUID uuid) {
        inTransition.remove(uuid);
    }

    /**
     * Whether this UUID has authenticated and is on its way into the play state. A mark whose
     * connection has closed belongs to a player who will never arrive, and is dropped here
     * rather than waiting for the next {@link #tick()}.
     */
    public static boolean isInTransition(UUID uuid) {
        GateSession session = inTransition.get(uuid);
        if (session == null) return false;
        if (!session.isConnected()) {
            inTransition.remove(uuid, session);
            return false;
        }
        return true;
    }

    /** Completes auth for this session: transitions it from configuration phase into play. */
    public static void complete(GateSession session) {
        Entry e = pending.remove(session);
        if (e != null) {
            session.release();
        }
    }

    /** Disconnect every other pending entry with the same UUID (used on authenticated takeover). */
    public static void disconnectOthers(UUID uuid, GateSession self, GateMessage reason) {
        for (Entry e : new ArrayList<>(pending.values())) {
            if (e.session != self && e.uuid.equals(uuid)) {
                pending.remove(e.session);
                e.session.disconnect(reason);
            }
        }
    }

    public static void remove(GateSession session) {
        pending.remove(session);
    }

    /** Returns the awaiting-admin entry matching this username, if any (case-insensitive). */
    public static @Nullable Entry findAwaitingAdminByName(String username) {
        for (Entry e : pending.values()) {
            if (e.pendingPublicKey != null && username.equalsIgnoreCase(e.username)) return e;
        }
        return null;
    }

    /** All entries currently awaiting admin approval (used for /gate allow tab-complete). */
    public static Collection<Entry> getAwaitingAdminEntries() {
        List<Entry> out = new ArrayList<>();
        for (Entry e : pending.values()) {
            if (e.pendingPublicKey != null) out.add(e);
        }
        return Collections.unmodifiableList(out);
    }

    /**
     * Called each server tick to drop entries whose challenge has timed out, to reap sessions
     * whose connection died without the platform telling us about it, and to forget
     * in-transition marks left behind by a player who never reached the play state.
     */
    public static void tick() {
        long now = System.currentTimeMillis();
        long timeoutMs = GateConfig.INSTANCE.authTimeoutSeconds * 1000L;
        inTransition.values().removeIf(session -> !session.isConnected());
        for (Entry e : new ArrayList<>(pending.values())) {
            if (!e.session.isConnected()) {
                pending.remove(e.session, e);
            } else if (now - e.createdMs > timeoutMs) {
                if (pending.remove(e.session, e)) {
                    e.session.disconnect(GateMessage.NOT_AUTHORIZED);
                }
            }
        }
    }
}
