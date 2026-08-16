package com.thegameratort.mcgatekeeper.core.platform;

import com.thegameratort.mcgatekeeper.core.protocol.GateProtocol;

/**
 * A message shown to a player, as a translation key plus an English fallback.
 *
 * <p>The keys live in the client mod's language files, so a player who reaches these
 * screens always has the translations. The fallback only matters for the odd client that
 * somehow speaks the protocol without shipping the assets.
 */
public record GateMessage(String key, String fallback) {

    public static final GateMessage SESSION_ALREADY_ACTIVE = new GateMessage(
        "disconnect.mcgatekeeper.session_already_active",
        "An authenticated session for your account is already active");

    /**
     * The same refusal, plus the advice to wait and retry. Used only by Paper, and only at
     * login: there the newcomer is turned away before it is ever offered a challenge, so it
     * is also turned away when the session holding the slot is the player's own crashed one,
     * still occupying it until the server's read timeout drops it. Telling them to wait is
     * the whole difference between "reconnect in a moment" and "this mod is broken".
     *
     * <p>Fabric needs no equivalent: an authenticated newcomer takes over its own stale
     * session immediately.
     */
    public static final GateMessage SESSION_ACTIVE_RETRY = new GateMessage(
        "disconnect.mcgatekeeper.session_active_retry",
        "An authenticated session for your account is already active.\n"
            + "If that was you, it may still be closing — wait about 30 seconds and reconnect.");

    public static final GateMessage NEW_CONNECTION = new GateMessage(
        "disconnect.mcgatekeeper.new_connection",
        "Disconnected: new authenticated connection from your account");

    public static final GateMessage NOT_AUTHORIZED = new GateMessage(
        "disconnect.mcgatekeeper.not_authorized",
        "Not authorized");

    /**
     * Shown to clients that do not speak the McGatekeeper protocol. Deliberately plain
     * literals rather than translation keys: a client without the mod has no translations at
     * all, and an outdated client ships no entry for a newly added key, so a translatable
     * would only ever render its fallback here.
     */
    public static final String MOD_REQUIRED = """
        Access to this server is restricted.
        Install McGatekeeper %s or newer to connect.""".formatted(GateProtocol.MIN_CLIENT_VERSION);

    /** Shown to a client that has the mod, but an older protocol than this server speaks. */
    public static final String OUTDATED_CLIENT = """
        Your McGatekeeper mod is out of date.
        Update to %s or newer to connect.""".formatted(GateProtocol.MIN_CLIENT_VERSION);

    /** Shown when the client is the newer one — nothing the player can fix by updating. */
    public static final String SERVER_OUTDATED = """
        This server is running an older version of McGatekeeper.
        Ask the server administrator to update it.""";
}
