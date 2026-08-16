package com.thegameratort.mcgatekeeper.core.command;

import com.thegameratort.mcgatekeeper.core.GateCore;
import com.thegameratort.mcgatekeeper.core.auth.Ed25519Util;
import com.thegameratort.mcgatekeeper.core.auth.KeyStore;
import com.thegameratort.mcgatekeeper.core.auth.PendingAuthManager;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The behaviour behind {@code /gate allow|reset|list}, kept away from any one platform's
 * command framework so both of them say and do exactly the same thing.
 */
public final class GateAdmin {

    /**
     * @param ok      whether the command did what was asked
     * @param changed whether it changed server state — platforms that echo operator actions
     *                to other admins (Fabric's {@code sendFeedback} broadcast flag) use this
     * @param lines   what to print; a failed response carries a single error line
     */
    public record Response(boolean ok, boolean changed, List<String> lines) {
        static Response error(String line) {
            return new Response(false, false, List.of(line));
        }

        /** A state change worth telling other operators about. */
        static Response changed(String line) {
            return new Response(true, true, List.of(line));
        }

        /** A read-only answer meant only for whoever asked. */
        static Response info(List<String> lines) {
            return new Response(true, false, List.copyOf(lines));
        }
    }

    private GateAdmin() {}

    // -------------------------------------------------------------------------
    // /gate allow <player> <label>
    // -------------------------------------------------------------------------

    public static Response allow(String playerName, String label) {
        PendingAuthManager.Entry entry = PendingAuthManager.findAwaitingAdminByName(playerName);
        if (entry == null) {
            return Response.error(playerName + " is not currently awaiting admin approval.");
        }

        GateCore.KEY_STORE.addKey(entry.uuid, entry.username, label, entry.pendingPublicKey);
        GateCore.KEY_STORE.save();

        // Same handoff as an authenticated response, so the same lock: once the entry leaves
        // `pending` the UUID looks free until the player reaches play, and a sibling arriving
        // in that window must not be parked on the waiting screen behind them.
        PendingAuthManager.markInTransition(entry.session);
        PendingAuthManager.complete(entry.session);
        return Response.changed("Registered key [" + label + "] for " + entry.username + " and released.");
    }

    // -------------------------------------------------------------------------
    // /gate reset <player> [<label>]
    // -------------------------------------------------------------------------

    public static Response resetAll(UUID uuid, String playerName) {
        GateCore.KEY_STORE.removeAllKeys(uuid);
        GateCore.KEY_STORE.save();
        return Response.changed("Removed all keys for " + playerName + ".");
    }

    public static Response resetLabel(UUID uuid, String playerName, String label) {
        boolean removed = GateCore.KEY_STORE.removeKey(uuid, label);
        GateCore.KEY_STORE.save();
        if (!removed) {
            return Response.error("No key with label '" + label + "' found for " + playerName + ".");
        }
        return Response.changed("Removed key [" + label + "] for " + playerName + ".");
    }

    // -------------------------------------------------------------------------
    // /gate list <player>
    // -------------------------------------------------------------------------

    public static Response list(UUID uuid, String playerName) {
        List<KeyStore.KeyEntry> keys = GateCore.KEY_STORE.getKeys(uuid);
        if (keys.isEmpty()) {
            return Response.info(List.of(playerName + " has no registered keys."));
        }

        List<String> lines = new ArrayList<>();
        lines.add(playerName + " — " + keys.size() + " key(s):");
        for (KeyStore.KeyEntry entry : keys) {
            lines.add("  [" + entry.label() + "]  fp: " + Ed25519Util.fingerprint(entry.publicKey()) + "...");
        }
        return Response.info(lines);
    }

    // -------------------------------------------------------------------------
    // Tab-completion sources
    // -------------------------------------------------------------------------

    /** Names currently parked on the awaiting-admin screen, for {@code /gate allow}. */
    public static List<String> awaitingAdminNames() {
        List<String> names = new ArrayList<>();
        for (PendingAuthManager.Entry e : PendingAuthManager.getAwaitingAdminEntries()) {
            names.add(e.username);
        }
        return names;
    }

    /** Names of every player with at least one registered key, for {@code /gate reset|list}. */
    public static List<String> knownPlayerNames() {
        List<String> names = new ArrayList<>();
        for (String uuidStr : GateCore.KEY_STORE.getAllUuids()) {
            try {
                names.add(GateCore.KEY_STORE.getUsername(UUID.fromString(uuidStr)));
            } catch (IllegalArgumentException ignored) {
                // Skip malformed keys in players.json rather than breaking completion.
            }
        }
        return names;
    }

    /** Labels registered for a player, for {@code /gate reset <player> <label>}. */
    public static List<String> keyLabels(UUID uuid) {
        List<String> labels = new ArrayList<>();
        for (KeyStore.KeyEntry entry : GateCore.KEY_STORE.getKeys(uuid)) {
            labels.add(entry.label());
        }
        return labels;
    }
}
