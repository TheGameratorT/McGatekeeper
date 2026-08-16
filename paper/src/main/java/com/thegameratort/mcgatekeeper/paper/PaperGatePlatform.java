package com.thegameratort.mcgatekeeper.paper;

import com.thegameratort.mcgatekeeper.core.platform.GateMessage;
import com.thegameratort.mcgatekeeper.core.platform.GatePlatform;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.UUID;

public final class PaperGatePlatform implements GatePlatform {

    @Override
    public boolean isPlayerInPlay(UUID uuid) {
        return Bukkit.getPlayer(uuid) != null;
    }

    @Override
    public void disconnectDuplicateLogins(UUID uuid) {
        Player existing = Bukkit.getPlayer(uuid);
        if (existing != null) {
            existing.kick(Component.translatable(
                GateMessage.NEW_CONNECTION.key(), GateMessage.NEW_CONNECTION.fallback()));
        }
    }
}
