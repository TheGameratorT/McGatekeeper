package com.thegameratort.mcgatekeeper.client.screen;

import com.thegameratort.mcgatekeeper.core.auth.Ed25519Util;
import com.thegameratort.mcgatekeeper.client.auth.ClientKeyStore;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.List;
import java.util.function.BiConsumer;

public class ServerKeyListWidget extends ObjectSelectionList<ServerKeyListWidget.KeyEntry> {

    public ServerKeyListWidget(Minecraft client, int x, int y, int width, int height, int itemHeight) {
        super(client, width, height, y, itemHeight);
        setX(x);
    }

    @Override
    public int getRowWidth() {
        return getWidth() - 36;
    }

    public void populate(List<ClientKeyStore.KeyEntry> entries, BiConsumer<ClientKeyStore.KeyEntry, Boolean> onRemove) {
        clearEntries();
        for (ClientKeyStore.KeyEntry entry : entries) {
            addEntry(new KeyEntry(entry, onRemove));
        }
        if (!children().isEmpty()) {
            setSelected(children().get(0));
        }
    }

    public static class KeyEntry extends ObjectSelectionList.Entry<KeyEntry> {
        private static final int BTN_SIZE = 14;
        private static final int PAD = 5;
        private static final Identifier CROSS_BTN = Identifier.withDefaultNamespace("widget/cross_button");
        private static final Identifier CROSS_BTN_HOV = Identifier.withDefaultNamespace("widget/cross_button_highlighted");

        private final ClientKeyStore.KeyEntry data;
        private final BiConsumer<ClientKeyStore.KeyEntry, Boolean> onRemove;
        private final String address;
        private final String keyLabel;

        KeyEntry(ClientKeyStore.KeyEntry data, BiConsumer<ClientKeyStore.KeyEntry, Boolean> onRemove) {
            this.data = data;
            this.onRemove = onRemove;
            this.address = data.lastKnownAddress();
            this.keyLabel = "Server: " + Ed25519Util.fingerprint(data.serverKeyB64())
                    + "  →  Client: " + Ed25519Util.fingerprint(data.clientPublicKeyB64());
        }

        @Override
        public void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, boolean hovered, float a) {
            Minecraft mc = Minecraft.getInstance();
            int x = getX();
            int y = getY();
            int w = getWidth();
            int h = getHeight();

            int bx = x + w - BTN_SIZE - PAD;
            int by = y + (h - BTN_SIZE) / 2;
            boolean btnHov = hovered && mouseX >= bx && mouseX < bx + BTN_SIZE
                    && mouseY >= by && mouseY < by + BTN_SIZE;

            if (address != null) {
                graphics.text(mc.font, address, x + PAD, y + 3, 0xFFAAAAAA);
                graphics.text(mc.font, keyLabel, x + PAD, y + 14, 0xFFFFFFFF);
            } else {
                graphics.text(mc.font, keyLabel, x + PAD, y + (h - 8) / 2, 0xFFFFFFFF);
            }
            graphics.blitSprite(RenderPipelines.GUI_TEXTURED,
                    btnHov ? CROSS_BTN_HOV : CROSS_BTN,
                    bx, by, BTN_SIZE, BTN_SIZE);
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
            if (event.button() != 0) return false;
            int bx = getX() + getWidth() - BTN_SIZE - PAD;
            int by = getY() + (getHeight() - BTN_SIZE) / 2;
            if (event.x() >= bx && event.x() < bx + BTN_SIZE && event.y() >= by && event.y() < by + BTN_SIZE) {
                onRemove.accept(data, event.hasShiftDown());
            }
            return true;
        }

        @Override
        public Component getNarration() {
            return address != null
                ? Component.literal(address + "  •  " + keyLabel)
                : Component.literal(keyLabel);
        }
    }
}
