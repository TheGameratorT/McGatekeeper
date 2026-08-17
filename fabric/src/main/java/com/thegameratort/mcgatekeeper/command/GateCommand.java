package com.thegameratort.mcgatekeeper.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.thegameratort.mcgatekeeper.core.command.GateAdmin;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.players.NameAndId;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

public class GateCommand {

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher, CommandBuildContext registryAccess, Commands.CommandSelection environment) {
        dispatcher.register(
            literal("gate")
                .requires(Commands.hasPermission(Commands.LEVEL_ADMINS))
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

    private static CompletableFuture<Suggestions> suggestPendingPlayers(CommandContext<CommandSourceStack> ctx, SuggestionsBuilder builder) {
        GateAdmin.awaitingAdminNames().forEach(builder::suggest);
        return builder.buildFuture();
    }

    private static CompletableFuture<Suggestions> suggestKnownPlayers(CommandContext<CommandSourceStack> ctx, SuggestionsBuilder builder) {
        GateAdmin.knownPlayerNames().forEach(builder::suggest);
        return builder.buildFuture();
    }

    private static CompletableFuture<Suggestions> suggestKeyLabels(CommandContext<CommandSourceStack> ctx, SuggestionsBuilder builder) {
        UUID uuid = lookupUuid(StringArgumentType.getString(ctx, "player"), ctx.getSource());
        if (uuid != null) GateAdmin.keyLabels(uuid).forEach(builder::suggest);
        return builder.buildFuture();
    }

    // -------------------------------------------------------------------------
    // Executors
    // -------------------------------------------------------------------------

    private static int executeAllow(CommandContext<CommandSourceStack> ctx) {
        return report(ctx.getSource(), GateAdmin.allow(
            StringArgumentType.getString(ctx, "player"),
            StringArgumentType.getString(ctx, "label")));
    }

    private static int executeResetAll(CommandContext<CommandSourceStack> ctx) {
        String playerName = StringArgumentType.getString(ctx, "player");
        UUID uuid = resolveUuid(playerName, ctx.getSource());
        if (uuid == null) return 0;
        return report(ctx.getSource(), GateAdmin.resetAll(uuid, playerName));
    }

    private static int executeResetLabel(CommandContext<CommandSourceStack> ctx) {
        String playerName = StringArgumentType.getString(ctx, "player");
        UUID uuid = resolveUuid(playerName, ctx.getSource());
        if (uuid == null) return 0;
        return report(ctx.getSource(), GateAdmin.resetLabel(uuid, playerName,
            StringArgumentType.getString(ctx, "label")));
    }

    private static int executeList(CommandContext<CommandSourceStack> ctx) {
        String playerName = StringArgumentType.getString(ctx, "player");
        UUID uuid = resolveUuid(playerName, ctx.getSource());
        if (uuid == null) return 0;
        return report(ctx.getSource(), GateAdmin.list(uuid, playerName));
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static int report(CommandSourceStack source, GateAdmin.Response response) {
        if (!response.ok()) {
            response.lines().forEach(line -> source.sendFailure(Component.literal(line)));
            return 0;
        }
        for (String line : response.lines()) {
            source.sendSuccess(() -> Component.literal(line), response.changed());
        }
        return 1;
    }

    /** Resolves a UUID for reset and list, reporting to the source when the name is unknown. */
    private static UUID resolveUuid(String playerName, CommandSourceStack source) {
        UUID uuid = lookupUuid(playerName, source);
        if (uuid == null) source.sendFailure(Component.literal("Could not find player: " + playerName));
        return uuid;
    }

    private static UUID lookupUuid(String playerName, CommandSourceStack source) {
        var online = source.getServer().getPlayerList().getPlayerByName(playerName);
        if (online != null) return online.getUUID();

        Optional<NameAndId> profile = source.getServer().services().nameToIdCache().get(playerName);
        return profile.map(NameAndId::id).orElse(null);
    }
}
