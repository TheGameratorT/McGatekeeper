package com.thegameratort.mcgatekeeper.mixin.client;

import com.thegameratort.mcgatekeeper.client.auth.ClientAuthState;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(ConnectScreen.class)
public class ConnectScreenMixin {

    @ModifyArg(
        method = "extractRenderState",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;centeredText(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)V"),
        index = 1
    )
    private Component gate_awaitingAdminText(Component original) {
        if (!ClientAuthState.isAwaitingAdmin()) return original;
        long elapsed = (System.currentTimeMillis() - ClientAuthState.getStartMs()) / 1000L;
        int remaining = Math.max(0, ClientAuthState.getTimeoutSeconds() - (int) elapsed);
        return Component.translatable("connect.mcgatekeeper.awaiting_admin", remaining);
    }
}
