package com.thegameratort.mcgatekeeper.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.thegameratort.mcgatekeeper.core.command.GateAdmin;
import net.minecraft.command.CommandRegistryAccess;
import net.minecraft.command.permission.Permission;
import net.minecraft.command.permission.PermissionLevel;
import net.minecraft.server.PlayerConfigEntry;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.text.Text;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static net.minecraft.server.command.CommandManager.argument;
import static net.minecraft.server.command.CommandManager.literal;

public class GateCommand {

    public static void register(CommandDispatcher<ServerCommandSource> dispatcher, CommandRegistryAccess registryAccess, CommandManager.RegistrationEnvironment environment) {
        dispatcher.register(
            literal("gate")
                .requires(source -> source.getPermissions().hasPermission(new Permission.Level(PermissionLevel.ADMINS)))
                .then(literal("allow")
                    .then(argument("player", StringArgumentType.word())
                        .suggests(GateCommand::suggestPendingPlayers)
                        .then(argument("label", StringArgumentType.word())
                            .executes(GateCommand::executeAllow))))
                .then(literal("reset")
                    .then(argument("player", StringArgumentType.word())
                        .suggests(GateCommand::suggestKnownPlayers)
                        .executes(GateCommand::executeResetAll)
                        .then(argument("label", StringArgumentType.word())
                            .suggests(GateCommand::suggestKeyLabels)
                            .executes(GateCommand::executeResetLabel))))
                .then(literal("list")
                    .then(argument("player", StringArgumentType.word())
                        .suggests(GateCommand::suggestKnownPlayers)
                        .executes(GateCommand::executeList)))
        );
    }

    // -------------------------------------------------------------------------
    // Suggestion providers
    // -------------------------------------------------------------------------

    private static CompletableFuture<Suggestions> suggestPendingPlayers(CommandContext<ServerCommandSource> ctx, SuggestionsBuilder builder) {
        GateAdmin.awaitingAdminNames().forEach(builder::suggest);
        return builder.buildFuture();
    }

    private static CompletableFuture<Suggestions> suggestKnownPlayers(CommandContext<ServerCommandSource> ctx, SuggestionsBuilder builder) {
        GateAdmin.knownPlayerNames().forEach(builder::suggest);
        return builder.buildFuture();
    }

    private static CompletableFuture<Suggestions> suggestKeyLabels(CommandContext<ServerCommandSource> ctx, SuggestionsBuilder builder) {
        UUID uuid = lookupUuid(StringArgumentType.getString(ctx, "player"), ctx.getSource());
        if (uuid != null) GateAdmin.keyLabels(uuid).forEach(builder::suggest);
        return builder.buildFuture();
    }

    // -------------------------------------------------------------------------
    // Executors
    // -------------------------------------------------------------------------

    private static int executeAllow(CommandContext<ServerCommandSource> ctx) {
        return report(ctx.getSource(), GateAdmin.allow(
            StringArgumentType.getString(ctx, "player"),
            StringArgumentType.getString(ctx, "label")));
    }

    private static int executeResetAll(CommandContext<ServerCommandSource> ctx) {
        String playerName = StringArgumentType.getString(ctx, "player");
        UUID uuid = resolveUuid(playerName, ctx.getSource());
        if (uuid == null) return 0;
        return report(ctx.getSource(), GateAdmin.resetAll(uuid, playerName));
    }

    private static int executeResetLabel(CommandContext<ServerCommandSource> ctx) {
        String playerName = StringArgumentType.getString(ctx, "player");
        UUID uuid = resolveUuid(playerName, ctx.getSource());
        if (uuid == null) return 0;
        return report(ctx.getSource(), GateAdmin.resetLabel(uuid, playerName,
            StringArgumentType.getString(ctx, "label")));
    }

    private static int executeList(CommandContext<ServerCommandSource> ctx) {
        String playerName = StringArgumentType.getString(ctx, "player");
        UUID uuid = resolveUuid(playerName, ctx.getSource());
        if (uuid == null) return 0;
        return report(ctx.getSource(), GateAdmin.list(uuid, playerName));
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static int report(ServerCommandSource source, GateAdmin.Response response) {
        if (!response.ok()) {
            response.lines().forEach(line -> source.sendError(Text.literal(line)));
            return 0;
        }
        for (String line : response.lines()) {
            source.sendFeedback(() -> Text.literal(line), response.changed());
        }
        return 1;
    }

    /** Resolves a UUID for reset and list, reporting to the source when the name is unknown. */
    private static UUID resolveUuid(String playerName, ServerCommandSource source) {
        UUID uuid = lookupUuid(playerName, source);
        if (uuid == null) source.sendError(Text.literal("Could not find player: " + playerName));
        return uuid;
    }

    private static UUID lookupUuid(String playerName, ServerCommandSource source) {
        var online = source.getServer().getPlayerManager().getPlayer(playerName);
        if (online != null) return online.getUuid();

        Optional<PlayerConfigEntry> profile = source.getServer().getApiServices().nameToIdCache().findByName(playerName);
        return profile.map(PlayerConfigEntry::id).orElse(null);
    }
}
