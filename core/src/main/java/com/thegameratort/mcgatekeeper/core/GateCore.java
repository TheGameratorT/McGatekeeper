package com.thegameratort.mcgatekeeper.core;

import com.thegameratort.mcgatekeeper.core.auth.KeyStore;
import com.thegameratort.mcgatekeeper.core.auth.ServerIdentity;
import com.thegameratort.mcgatekeeper.core.config.GateConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;

/**
 * Entry point for the platform-independent half of McGatekeeper.
 *
 * <p>Everything under {@code com.thegameratort.mcgatekeeper.core} is plain Java: it knows
 * nothing about Fabric, Bukkit or Minecraft itself. Each platform module (fabric, paper)
 * supplies a {@link com.thegameratort.mcgatekeeper.core.platform.GatePlatform} and one
 * {@link com.thegameratort.mcgatekeeper.core.platform.GateSession} per connecting player,
 * and the shared code drives the authentication state machine.
 */
public final class GateCore {

    public static final Logger LOGGER = LoggerFactory.getLogger("mcgatekeeper");

    public static final KeyStore KEY_STORE = new KeyStore();

    private GateCore() {}

    /**
     * Loads the config and the registered player keys from {@code dataDir}, creating them
     * with defaults on first run.
     *
     * <p>The server signing identity is loaded separately via {@link ServerIdentity#load},
     * because a missing or unwritable {@code server.key} is fatal and platforms differ on
     * when they can safely abort startup.
     */
    public static void load(Path dataDir) {
        GateConfig.load(dataDir);
        KEY_STORE.load(dataDir);
    }
}
