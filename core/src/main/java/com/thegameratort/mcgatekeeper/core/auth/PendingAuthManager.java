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
import java.util.Set;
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
     * UUIDs that have authenticated but haven't yet entered the play state.
     * Closes the race where a sibling unknown-key response arrives between
     * {@link #complete} and the platform's join callback.
     */
    private static final Set<UUID> inTransition = ConcurrentHashMap.newKeySet();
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
            if (inTransition.contains(self.uuid)) return false;
            for (Entry other : pending.values()) {
                if (other != self && other.uuid.equals(self.uuid)) {
                    return false;
                }
            }
            self.pendingPublicKey = publicKey;
            return true;
        }
    }

    /** Mark a UUID as authenticated and transitioning to play; cleared once it joins. */
    public static void markInTransition(UUID uuid) {
        inTransition.add(uuid);
    }

    public static void clearInTransition(UUID uuid) {
        inTransition.remove(uuid);
    }

    /** Whether this UUID has authenticated and is on its way into the play state. */
    public static boolean isInTransition(UUID uuid) {
        return inTransition.contains(uuid);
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
     * Called each server tick to drop entries whose challenge has timed out, and to reap
     * sessions whose connection died without the platform telling us about it.
     */
    public static void tick() {
        long now = System.currentTimeMillis();
        long timeoutMs = GateConfig.INSTANCE.authTimeoutSeconds * 1000L;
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
