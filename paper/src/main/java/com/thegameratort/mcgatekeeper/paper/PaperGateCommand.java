package com.thegameratort.mcgatekeeper.paper;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.thegameratort.mcgatekeeper.core.GateCore;
import com.thegameratort.mcgatekeeper.core.command.GateAdmin;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.UUID;

/**
 * {@code /gate allow|reset|list} for Paper, on the server's own Brigadier dispatcher so the
 * tree and its tab-completion match the Fabric command exactly.
 */
public final class PaperGateCommand {

    public static final String PERMISSION = "mcgatekeeper.admin";

    private PaperGateCommand() {}

    public static void register(Commands commands) {
        commands.register(
            Commands.literal("gate")
                .requires(source -> source.getSender().hasPermission(PERMISSION))
                .then(Commands.literal("allow")
                    .then(Commands.argument("player", StringArgumentType.word())
                        .suggests(suggesting(ctx -> GateAdmin.awaitingAdminNames()))
                        .then(Commands.argument("label", StringArgumentType.word())
                            .executes(PaperGateCommand::executeAllow))))
                .then(Commands.literal("reset")
                    .then(Commands.argument("player", StringArgumentType.word())
                        .suggests(suggesting(ctx -> GateAdmin.knownPlayerNames()))
                        .executes(PaperGateCommand::executeResetAll)
                        .then(Commands.argument("label", StringArgumentType.word())
                            .suggests(suggesting(PaperGateCommand::labelsForArgument))
                            .executes(PaperGateCommand::executeResetLabel))))
                .then(Commands.literal("list")
                    .then(Commands.argument("player", StringArgumentType.word())
                        .suggests(suggesting(ctx -> GateAdmin.knownPlayerNames()))
                        .executes(PaperGateCommand::executeList)))
                .build(),
            "Manage McGatekeeper player keys");
    }

    // -------------------------------------------------------------------------
    // Executors
    // -------------------------------------------------------------------------

    private static int executeAllow(CommandContext<CommandSourceStack> ctx) {
        return report(ctx, GateAdmin.allow(
            StringArgumentType.getString(ctx, "player"),
            StringArgumentType.getString(ctx, "label")));
    }

    private static int executeResetAll(CommandContext<CommandSourceStack> ctx) {
        String playerName = StringArgumentType.getString(ctx, "player");
        UUID uuid = resolveUuid(ctx, playerName);
        if (uuid == null) return 0;
        return report(ctx, GateAdmin.resetAll(uuid, playerName));
    }

    private static int executeResetLabel(CommandContext<CommandSourceStack> ctx) {
        String playerName = StringArgumentType.getString(ctx, "player");
        UUID uuid = resolveUuid(ctx, playerName);
        if (uuid == null) return 0;
        return report(ctx, GateAdmin.resetLabel(uuid, playerName,
            StringArgumentType.getString(ctx, "label")));
    }

    private static int executeList(CommandContext<CommandSourceStack> ctx) {
        String playerName = StringArgumentType.getString(ctx, "player");
        UUID uuid = resolveUuid(ctx, playerName);
        if (uuid == null) return 0;
        return report(ctx, GateAdmin.list(uuid, playerName));
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static int report(CommandContext<CommandSourceStack> ctx, GateAdmin.Response response) {
        var sender = ctx.getSource().getSender();
        for (String line : response.lines()) {
            sender.sendMessage(response.ok()
                ? Component.text(line)
                : Component.text(line, NamedTextColor.RED));
        }
        if (response.changed()) {
            // Mirror Fabric's broadcast-to-operators behaviour for state changes.
            GateCore.LOGGER.info("[McGatekeeper] {}: {}", sender.getName(), response.lines().getFirst());
        }
        return response.ok() ? 1 : 0;
    }

    private static SuggestionProvider<CommandSourceStack> suggesting(
            java.util.function.Function<CommandContext<CommandSourceStack>, List<String>> source) {
        return (ctx, builder) -> {
            String remaining = builder.getRemainingLowerCase();
            for (String candidate : source.apply(ctx)) {
                if (candidate.toLowerCase(java.util.Locale.ROOT).startsWith(remaining)) {
                    builder.suggest(candidate);
                }
            }
            return builder.buildFuture();
        };
    }

    private static List<String> labelsForArgument(CommandContext<CommandSourceStack> ctx) {
        UUID uuid = lookupUuid(StringArgumentType.getString(ctx, "player"));
        return uuid == null ? List.of() : GateAdmin.keyLabels(uuid);
    }

    /** Resolves a UUID for reset and list, reporting to the sender when the name is unknown. */
    private static UUID resolveUuid(CommandContext<CommandSourceStack> ctx, String playerName) {
        UUID uuid = lookupUuid(playerName);
        if (uuid == null) {
            ctx.getSource().getSender().sendMessage(
                Component.text("Could not find player: " + playerName, NamedTextColor.RED));
        }
        return uuid;
    }

    private static UUID lookupUuid(String playerName) {
        Player online = Bukkit.getPlayerExact(playerName);
        if (online != null) return online.getUniqueId();

        // Everyone who has ever been through /gate allow is recorded with their username.
        for (String uuidStr : GateCore.KEY_STORE.getAllUuids()) {
            try {
                UUID uuid = UUID.fromString(uuidStr);
                if (playerName.equalsIgnoreCase(GateCore.KEY_STORE.getUsername(uuid))) return uuid;
            } catch (IllegalArgumentException ignored) {
                // Skip malformed keys in players.json.
            }
        }

        // Never getOfflinePlayer(String) here: that can block on a Mojang lookup.
        OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(playerName);
        return cached == null ? null : cached.getUniqueId();
    }
}
