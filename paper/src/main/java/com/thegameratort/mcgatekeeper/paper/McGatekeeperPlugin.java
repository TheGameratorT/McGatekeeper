package com.thegameratort.mcgatekeeper.paper;

import com.thegameratort.mcgatekeeper.core.GateCore;
import com.thegameratort.mcgatekeeper.core.auth.PendingAuthManager;
import com.thegameratort.mcgatekeeper.core.auth.ServerIdentity;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

import java.nio.file.Path;

public final class McGatekeeperPlugin extends JavaPlugin {

    @Override
    public void onEnable() {
        Path dataDir = getDataFolder().toPath();
        GateCore.load(dataDir);

        try {
            ServerIdentity.load(dataDir);
        } catch (RuntimeException e) {
            // Without a signing key the gate cannot prove who it is, and clients cannot
            // detect a relay. Disabling the plugin would leave the server wide open, so
            // take the whole server down instead.
            getSLF4JLogger().error("Cannot start without a server signing key — shutting down.", e);
            Bukkit.shutdown();
            return;
        }

        try {
            // The handshake rides on vanilla cookies, so there are no plugin channels to register.
            getServer().getPluginManager().registerEvents(new GateConnectionListener(this), this);

            getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS,
                event -> PaperGateCommand.register(event.registrar()));

            // Kick connections whose challenge went unanswered, and reap sessions whose
            // connection died while parked.
            getServer().getScheduler().runTaskTimer(this, PendingAuthManager::tick, 1L, 1L);
        } catch (Throwable t) {
            // The same rule as the signing key. A gate that failed to wire itself up must not
            // end as a merely disabled plugin: on the server this is meant for, that is an
            // offline-mode world admitting anyone who knows a username. `api-version` keeps
            // this jar off servers whose API is too old for the connection events, so reaching
            // here means something else broke — either way, refuse to run.
            getSLF4JLogger().error("Failed to install the gate — shutting down.", t);
            Bukkit.shutdown();
            return;
        }

        if (Bukkit.getOnlineMode()) {
            getSLF4JLogger().warn("Server is in online mode; McGatekeeper adds a second gate on top of Mojang authentication.");
        } else {
            getSLF4JLogger().info("Protected by McGatekeeper!");
        }
    }

    @Override
    public void onDisable() {
        getServer().getScheduler().cancelTasks(this);
    }
}
