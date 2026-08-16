package com.thegameratort.mcgatekeeper.core.platform;

import java.util.UUID;

/** The few server-wide operations the shared authentication logic needs from its host. */
public interface GatePlatform {

    /** Whether a player with this UUID is currently in the play state. */
    boolean isPlayerInPlay(UUID uuid);

    /** Kicks any in-play player holding this UUID, so an authenticated newcomer can take over. */
    void disconnectDuplicateLogins(UUID uuid);
}
