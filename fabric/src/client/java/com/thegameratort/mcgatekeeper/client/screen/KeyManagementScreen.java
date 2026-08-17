package com.thegameratort.mcgatekeeper.client.screen;

import com.thegameratort.mcgatekeeper.core.auth.Ed25519Util;
import com.thegameratort.mcgatekeeper.client.McgatekeeperClient;
import com.thegameratort.mcgatekeeper.client.auth.ClientKeyStore;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import java.io.IOException;
import java.nio.file.Path;

public class KeyManagementScreen extends Screen {

    private static final int BOTTOM_H = 86;
    private static final int LIST_TOP = 40;
    private static final int ITEM_H = 25;

    private final Screen parent;

    private ServerKeyListWidget keyList;

    private Component statusMsg = Component.empty();
    private int statusColor = 0xFFAAAAAA;

    public KeyManagementScreen(Screen parent) {
        super(Component.translatable("screen.mcgatekeeper.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int listHeight = Math.max(ITEM_H, this.height - LIST_TOP - BOTTOM_H);
        keyList = new ServerKeyListWidget(this.minecraft, 0, LIST_TOP, this.width, listHeight, ITEM_H);
        refreshList();
        addRenderableWidget(keyList);

        int sTop = this.height - BOTTOM_H;
        int totalW = 100 + 4 + 100 + 4 + 100;
        int bX = (this.width - totalW) / 2;

        addRenderableWidget(Button.builder(
                Component.translatable("screen.mcgatekeeper.export"),
                btn -> openExportDialog()
        ).bounds(bX, sTop + 35, 100, 20).build());

        addRenderableWidget(Button.builder(
                Component.translatable("screen.mcgatekeeper.import"),
                btn -> openImportDialog()
        ).bounds(bX + 104, sTop + 35, 100, 20).build());

        addRenderableWidget(Button.builder(
                Component.translatable("screen.mcgatekeeper.clear_all"),
                btn -> confirmClear()
        ).bounds(bX + 208, sTop + 35, 100, 20).build());

        addRenderableWidget(Button.builder(
                Component.translatable("gui.done"),
                btn -> onClose()
        ).bounds(this.width / 2 - 100, sTop + 60, 200, 20).build());
    }

    private void refreshList() {
        keyList.populate(
                McgatekeeperClient.KEY_STORE.getEntries(),
                (entry, immediate) -> {
                    if (immediate) {
                        McgatekeeperClient.KEY_STORE.removeEntry(entry.serverKeyB64());
                        refreshList();
                    } else {
                        confirmDelete(entry);
                    }
                }
        );
    }

    /**
     * Screen switching goes through {@code setScreenAndShow} rather than the plain setter
     * because that is the one spelling both supported Minecraft versions share: 26.1 has
     * {@code Minecraft.setScreen}, 26.2 moved it to {@code Gui.setScreen}, and both have this.
     * It costs one forced frame, which is nothing on a settings screen, and it is the only
     * thing standing between this mod and two separate builds. Do not "simplify" it.
     */
    private void confirmDelete(ClientKeyStore.KeyEntry entry) {
        String display = entry.lastKnownAddress() != null
                ? entry.lastKnownAddress()
                : Ed25519Util.fingerprint(entry.serverKeyB64());
        minecraft.setScreenAndShow(new ConfirmScreen(
                confirmed -> {
                    if (confirmed) {
                        McgatekeeperClient.KEY_STORE.removeEntry(entry.serverKeyB64());
                    }
                    minecraft.setScreenAndShow(this);
                },
                Component.translatable("screen.mcgatekeeper.delete_confirm_title"),
                Component.translatable("screen.mcgatekeeper.delete_confirm_body", display)
        ));
    }

    private String defaultFilePath() {
        return FabricLoader.getInstance().getGameDir().resolve("mcgatekeeper-keys.json").toString();
    }

    private void openExportDialog() {
        String def = defaultFilePath();
        Thread t = new Thread(() -> {
            String chosen = TinyFileDialogs.tinyfd_saveFileDialog(
                    "Export McGatekeeper Keys", def, null, null);
            if (chosen == null) return;
            Path path = Path.of(chosen);
            try {
                int count = McgatekeeperClient.KEY_STORE.exportTo(path);
                minecraft.execute(() -> {
                    statusMsg = Component.translatable("screen.mcgatekeeper.status.exported",
                            count, path.getFileName().toString());
                    statusColor = 0xFF55FF55;
                });
            } catch (IOException e) {
                minecraft.execute(() -> {
                    statusMsg = Component.translatable("screen.mcgatekeeper.status.error", e.getMessage());
                    statusColor = 0xFFFF5555;
                });
            }
        }, "mcgatekeeper-file-dialog");
        t.setDaemon(true);
        t.start();
    }

    private void openImportDialog() {
        String def = defaultFilePath();
        Thread t = new Thread(() -> {
            String chosen = TinyFileDialogs.tinyfd_openFileDialog(
                    "Import McGatekeeper Keys", def, null, null, false);
            if (chosen == null) return;
            Path path = Path.of(chosen);
            try {
                int[] result = McgatekeeperClient.KEY_STORE.importFrom(path);
                minecraft.execute(() -> {
                    statusMsg = Component.translatable("screen.mcgatekeeper.status.imported",
                            result[0], result[1]);
                    statusColor = result[0] > 0 ? 0xFF55FF55 : 0xFFAAAAAA;
                    refreshList();
                });
            } catch (IOException e) {
                minecraft.execute(() -> {
                    statusMsg = Component.translatable("screen.mcgatekeeper.status.error", e.getMessage());
                    statusColor = 0xFFFF5555;
                });
            }
        }, "mcgatekeeper-file-dialog");
        t.setDaemon(true);
        t.start();
    }

    private void confirmClear() {
        minecraft.setScreenAndShow(new ConfirmScreen(
                confirmed -> {
                    if (confirmed) {
                        McgatekeeperClient.KEY_STORE.getEntries()
                                .forEach(e -> McgatekeeperClient.KEY_STORE.removeEntry(e.serverKeyB64()));
                        statusMsg = Component.translatable("screen.mcgatekeeper.status.cleared");
                        statusColor = 0xFFAAAAAA;
                    }
                    minecraft.setScreenAndShow(this);
                },
                Component.translatable("screen.mcgatekeeper.clear_confirm_title"),
                Component.translatable("screen.mcgatekeeper.clear_confirm_body")
        ));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
        super.extractRenderState(graphics, mouseX, mouseY, a);

        graphics.centeredText(this.font, this.title, this.width / 2, 12, 0xFFFFFFFF);
        graphics.text(this.font,
                Component.translatable("screen.mcgatekeeper.server_keys"), 20, 28, 0xFFAAAAAA);

        int sTop = this.height - BOTTOM_H;
        graphics.centeredText(this.font,
                Component.translatable("screen.mcgatekeeper.warning"), this.width / 2, sTop + 7, 0xFFFFAA00);

        if (!statusMsg.getString().isEmpty()) {
            graphics.centeredText(this.font, statusMsg,
                    this.width / 2, sTop + 21, statusColor);
        }
    }

    @Override
    public void onClose() {
        minecraft.setScreenAndShow(parent);
    }
}
