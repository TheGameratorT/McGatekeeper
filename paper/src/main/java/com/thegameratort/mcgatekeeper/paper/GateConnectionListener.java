package com.thegameratort.mcgatekeeper.paper;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.thegameratort.mcgatekeeper.core.GateCore;
import com.thegameratort.mcgatekeeper.core.auth.AuthService;
import com.thegameratort.mcgatekeeper.core.auth.PendingAuthManager;
import com.thegameratort.mcgatekeeper.core.config.GateConfig;
import com.thegameratort.mcgatekeeper.core.platform.GateMessage;
import io.papermc.paper.connection.PlayerConfigurationConnection;
import io.papermc.paper.connection.PlayerLoginConnection;
import io.papermc.paper.event.connection.PlayerConnectionValidateLoginEvent;
import io.papermc.paper.event.connection.configuration.AsyncPlayerConnectionConfigureEvent;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.Plugin;

import java.util.UUID;

/**
 * Hooks the three points in a Paper connection's life that the gate cares about: the login
 * check that protects an already-authenticated session, the configuration phase where the
 * handshake happens, and the join that ends it.
 */
public final class GateConnectionListener implements Listener {

    /** Extra slack on top of the configured timeout before the parked thread gives up itself. */
    private static final long AWAIT_GRACE_MILLIS = 5_000L;

    private final Plugin plugin;

    public GateConnectionListener(Plugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Vanilla kicks an in-play player as soon as a second connection claims their UUID, and
     * it does so at login — before anyone has proved anything. On an offline-mode server
     * where UUIDs are just hashed usernames, that hands anyone who knows a name the power to
     * boot that player at will. Refusing the newcomer here happens earlier than the duplicate
     * kick, so the established session is never touched.
     *
     * <p>The cost is that a player whose client crashed is turned away from their own slot
     * until the server's read timeout reaps the dead connection, and nothing here can tell
     * that case from a genuine impostor — the newcomer is refused before it could prove
     * anything either way. Hence {@link GateMessage#SESSION_ACTIVE_RETRY} rather than the
     * bare refusal: waiting is the answer, and the player has no way to guess that.
     */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = false)
    public void onValidateLogin(PlayerConnectionValidateLoginEvent event) {
        if (!event.isAllowed()) return;
        if (!(event.getConnection() instanceof PlayerLoginConnection login)) return;

        UUID uuid = uuidOf(login);
        if (uuid == null) return;

        if (Bukkit.getPlayer(uuid) != null || PendingAuthManager.isInTransition(uuid)) {
            event.kickMessage(component(GateMessage.SESSION_ACTIVE_RETRY));
        }
    }

    /**
     * The gate itself. This event runs on Paper's configuration pool and the player stays in
     * the configuration phase until it returns, so blocking here is exactly the hold that
     * {@code GateConfigurationTask} provides on Fabric.
     */
    @EventHandler
    public void onConfigure(AsyncPlayerConnectionConfigureEvent event) {
        PlayerConfigurationConnection connection = event.getConnection();
        PaperGateSession session = null;
        try {
            PlayerProfile profile = connection.getProfile();
            UUID uuid = profile.getId();
            String username = profile.getName();
            if (uuid == null || username == null) {
                connection.disconnect(component(GateMessage.NOT_AUTHORIZED));
                return;
            }

            session = PaperGateSession.create(plugin, connection, uuid, username);
            AuthService.sendChallenge(session);

            long timeoutMillis = GateConfig.INSTANCE.authTimeoutSeconds * 1000L + AWAIT_GRACE_MILLIS;
            if (!session.awaitDecision(timeoutMillis)) {
                // Fail closed: never fall out of this handler with a live, unauthenticated
                // connection, because returning is what lets the player into the world.
                // A no-op whenever the session already decided its own fate — which is every
                // path we know of — but the guarantee should not rest on that reasoning.
                session.disconnect(GateMessage.NOT_AUTHORIZED);
            }
        } catch (Throwable t) {
            // Paper calls finishCurrentTask unconditionally once this handler returns, and
            // Bukkit swallows exceptions thrown by a listener, so anything escaping here would
            // put an unauthenticated player straight into the world. Refuse instead.
            GateCore.LOGGER.error("[McGatekeeper] Error while holding a connection at the gate; refusing it.", t);
            if (session != null) {
                session.disconnect(GateMessage.NOT_AUTHORIZED);
            } else {
                connection.disconnect(component(GateMessage.NOT_AUTHORIZED));
            }
        } finally {
            if (session != null) PendingAuthManager.remove(session);
        }
    }

    /** The player is safely in the player list; the UUID-occupied check takes over from here. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        PendingAuthManager.clearInTransition(event.getPlayer().getUniqueId());
    }

    private static PlayerProfile profileOf(PlayerLoginConnection login) {
        PlayerProfile profile = login.getAuthenticatedProfile();
        return profile != null ? profile : login.getUnsafeProfile();
    }

    private static UUID uuidOf(PlayerLoginConnection login) {
        PlayerProfile profile = profileOf(login);
        return profile == null ? null : profile.getId();
    }

    static Component component(GateMessage message) {
        return Component.translatable(message.key(), message.fallback());
    }
}
