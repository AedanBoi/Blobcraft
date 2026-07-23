package com.blob.blobcraft.client.discord.command;

import com.blob.blobcraft.client.discord.DiscordBootstrap;
import com.blob.blobcraft.client.discord.DiscordAccessCache;
import com.blob.blobcraft.client.discord.DiscordChannel;
import com.blob.blobcraft.client.discord.DiscordFriend;
import com.blob.blobcraft.client.discord.DiscordGuild;
import com.blob.blobcraft.client.discord.DiscordSession;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.network.chat.Component;

import java.util.Optional;

/**
 * Client commands:
 * <ul>
 *   <li>{@code /send friend <friend> <message>}</li>
 *   <li>{@code /send server <server> <channel> <message>}</li>
 * </ul>
 */
public final class DiscordSendCommand {
	private DiscordSendCommand() {
	}

	public static void register() {
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
				dispatcher.register(ClientCommands.literal("send")
						.then(ClientCommands.literal("friend")
								.then(ClientCommands.argument("friend", StringArgumentType.string())
										.suggests(FRIEND_SUGGESTIONS)
										.then(ClientCommands.argument("message", StringArgumentType.greedyString())
												.executes(DiscordSendCommand::executeFriend))))
						.then(ClientCommands.literal("server")
								.then(ClientCommands.argument("server", StringArgumentType.string())
										.suggests(SERVER_SUGGESTIONS)
										.then(ClientCommands.argument("channel", StringArgumentType.string())
												.suggests(CHANNEL_SUGGESTIONS)
												.then(ClientCommands.argument("message", StringArgumentType.greedyString())
														.executes(DiscordSendCommand::executeServer)))))));
	}

	private static final SuggestionProvider<FabricClientCommandSource> FRIEND_SUGGESTIONS = (context, builder) -> {
		DiscordSession session = DiscordBootstrap.getSession();
		if (session == null || !session.isReady()) {
			return builder.buildFuture();
		}
		String remaining = stripQuotes(builder.getRemainingLowerCase());
		// Friends are never cached on disk — completion reads live from the SDK.
		for (DiscordFriend friend : session.listFriends()) {
			String suggestion = friend.suggestion();
			if (suggestion == null || suggestion.isBlank()) {
				continue;
			}
			if (matchesSuggestion(remaining, suggestion)
					|| (friend.displayName() != null && matchesSuggestion(remaining, friend.displayName()))) {
				suggestQuoted(builder, suggestion);
			}
		}
		return builder.buildFuture();
	};

	private static final SuggestionProvider<FabricClientCommandSource> SERVER_SUGGESTIONS = (context, builder) -> {
		DiscordSession session = DiscordBootstrap.getSession();
		if (session == null || !session.isReady()) {
			return builder.buildFuture();
		}
		String remaining = stripQuotes(builder.getRemainingLowerCase());
		for (DiscordGuild guild : DiscordAccessCache.cachedGuilds()) {
			String suggestion = guild.suggestion();
			if (suggestion == null || suggestion.isBlank()) {
				continue;
			}
			if (matchesSuggestion(remaining, suggestion)) {
				suggestQuoted(builder, suggestion);
			}
		}
		return builder.buildFuture();
	};

	private static final SuggestionProvider<FabricClientCommandSource> CHANNEL_SUGGESTIONS = (context, builder) -> {
		DiscordSession session = DiscordBootstrap.getSession();
		if (session == null || !session.isReady()) {
			return builder.buildFuture();
		}
		String serverName = StringArgumentType.getString(context, "server");
		String remaining = stripQuotes(builder.getRemainingLowerCase());
		Optional<DiscordGuild> guild = DiscordAccessCache.findGuild(serverName);
		if (guild.isEmpty()) {
			return builder.buildFuture();
		}
		for (DiscordChannel channel : DiscordAccessCache.cachedChannels(guild.get().id())) {
			String suggestion = channel.suggestion();
			if (suggestion == null || suggestion.isBlank()) {
				continue;
			}
			if (matchesSuggestion(remaining, suggestion)) {
				suggestQuoted(builder, suggestion);
				}
		}
		return builder.buildFuture();
	};

	/**
	 * Names with spaces (or quotes) are suggested in double quotes so Brigadier keeps them as one argument.
	 * Example: {@code Animated Java} → {@code "Animated Java"}
	 */
	private static void suggestQuoted(SuggestionsBuilder builder, String value) {
		if (value.indexOf(' ') >= 0 || value.indexOf('"') >= 0) {
			builder.suggest('"' + value.replace("\"", "\\\"") + '"');
		} else {
			builder.suggest(value);
		}
	}

	private static String stripQuotes(String value) {
		if (value == null || value.isEmpty()) {
			return "";
		}
		String s = value;
		if (s.startsWith("\"")) {
			s = s.substring(1);
		}
		if (s.endsWith("\"") && s.length() > 1) {
			s = s.substring(0, s.length() - 1);
		}
		return s;
	}

	private static boolean matchesSuggestion(String remainingLower, String candidate) {
		if (remainingLower == null || remainingLower.isEmpty()) {
			return true;
		}
		String needle = remainingLower.toLowerCase();
		return candidate.toLowerCase().startsWith(needle)
				|| DiscordGuild.normalize(candidate).startsWith(DiscordGuild.normalize(needle));
	}

	private static int executeFriend(CommandContext<FabricClientCommandSource> context) {
		DiscordSession session = DiscordBootstrap.getSession();
		if (session == null || !session.isReady()) {
			context.getSource().sendError(Component.literal("Discord is not ready yet."));
			return 0;
		}

		String friendName = StringArgumentType.getString(context, "friend");
		String message = StringArgumentType.getString(context, "message");
		Optional<DiscordFriend> friend = session.findFriend(friendName);
		if (friend.isEmpty()) {
			context.getSource().sendError(Component.literal("No Discord friend matching \"" + friendName + "\"."));
			return 0;
		}

		DiscordFriend target = friend.get();
		FabricClientCommandSource source = context.getSource();
		session.sendDirectMessage(target.userId(), message, ok -> {
			if (ok) {
				source.sendFeedback(Component.literal("Sent Discord DM to " + target.suggestion() + ": " + message));
			} else {
				source.sendError(Component.literal("Failed to send Discord DM to " + target.suggestion() + "."));
			}
		});
		return 1;
	}

	private static int executeServer(CommandContext<FabricClientCommandSource> context) {
		DiscordSession session = DiscordBootstrap.getSession();
		if (session == null || !session.isReady()) {
			context.getSource().sendError(Component.literal("Discord is not ready yet."));
			return 0;
		}

		String serverName = StringArgumentType.getString(context, "server");
		String channelName = StringArgumentType.getString(context, "channel");
		String message = StringArgumentType.getString(context, "message");
		FabricClientCommandSource source = context.getSource();

		Optional<DiscordGuild> guildOpt = DiscordAccessCache.findGuild(serverName);
		if (guildOpt.isEmpty()) {
			source.sendError(Component.literal(
					"No linked Discord server matching \"" + serverName + "\". The access cache may still be loading."));
			return 0;
		}
		DiscordGuild guild = guildOpt.get();
		Optional<DiscordChannel> channelOpt = DiscordAccessCache.findChannel(guild.id(), channelName);
		if (channelOpt.isEmpty()) {
			source.sendError(Component.literal(
					"No linked channel matching \"" + channelName + "\" in " + guild.suggestion() + "."));
			return 0;
		}
		DiscordChannel channel = channelOpt.get();
		session.sendChannelMessage(channel, message, error -> {
			if (error == null) {
				source.sendFeedback(Component.literal(
						"Sent to #" + channel.suggestion() + " in " + guild.suggestion() + ": " + message));
			} else {
				source.sendError(Component.literal(error));
			}
		});
		return 1;
	}
}
