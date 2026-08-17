package com.thegameratort.mcgatekeeper.mixin;

import com.thegameratort.mcgatekeeper.core.config.GateConfig;
import net.minecraft.server.dedicated.DedicatedServer;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(DedicatedServer.class)
public class DedicatedServerMixin {

    @Shadow @Final private static Logger LOGGER;

    // The offline-mode check in initServer is `if (!usesAuthentication()) { LOGGER.warn x4 }`.
    // Returning true from the first usesAuthentication() call makes the branch skip the whole
    // block. ordinal = 0 targets that specific call; ordinal = 1 is the unrelated
    // resolveOfflineUsers check later in the method.
    @Redirect(
        method = "initServer",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/dedicated/DedicatedServer;usesAuthentication()Z", ordinal = 0)
    )
    private boolean gate_replaceOfflineWarning(DedicatedServer instance) {
        boolean online = instance.usesAuthentication();
        if (!online && GateConfig.INSTANCE.replaceOfflineModeWarning) {
            LOGGER.info("Protected by McGatekeeper!");
            return true;
        }
        return online;
    }
}
