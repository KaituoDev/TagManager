package fun.kaituo.tagmanager;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.Message;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.model.user.User;
import net.luckperms.api.model.user.UserManager;
import net.luckperms.api.node.NodeType;
import net.luckperms.api.node.matcher.NodeMatcher;
import net.luckperms.api.node.types.PermissionNode;
import net.luckperms.api.node.types.PrefixNode;
import org.slf4j.Logger;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Platform-neutral commands. Platform modules provide source access and dialog rendering.
 */
public abstract class TagCommands<S> {
    private static final MiniMessage MINI_MESSAGE = TagText.miniMessage();
    private final Logger logger;
    private final TagsMap config;
    private final TagDialogRenderer dialogs;
    private final WriteQueue<String> namedWrites = new WriteQueue<>();
    private final WriteQueue<UUID> writes = new WriteQueue<>();

    protected TagCommands(TagsMap config, Logger logger, TagDialogRenderer dialogs) {
        this.config = config;
        this.logger = logger;
        this.dialogs = dialogs;
    }

    protected abstract Predicate<S> checkPermission(String permission);

    protected abstract Audience audience(S source);

    protected abstract Optional<UUID> playerId(S source);

    protected abstract Optional<String> playerName(S source);

    protected abstract boolean isOperator(S source);

    protected abstract Collection<String> playerNames(S source);

    protected abstract Message commandTooltip(Component component);

    /** Schedules game/platform API interactions on that platform's safe thread. */
    protected abstract Executor mainThreadExecutor();

    public final void register(CommandDispatcher<S> dispatcher) {
        dispatcher.register(literal("tags").executes(this::ui)
                .then(literal("help").executes(this::usage))
                .then(literal("list").executes(this::list))
                .then(literal("listall").requires(checkPermission("kaituotags.command.listall")).executes(this::listAll))
                .then(literal("reload").requires(checkPermission("kaituotags.command.reload")).executes(this::reload))
                .then(literal("create").requires(checkPermission("kaituotags.command.create")).then(argument("id", StringArgumentType.word()).then(argument("format", StringArgumentType.string()).executes(this::createWithFormat).then(argument("description", StringArgumentType.greedyString()).executes(this::createWithFormatDesc)))))
                .then(literal("delete").requires(checkPermission("kaituotags.command.delete")).then(argument("id", StringArgumentType.word()).suggests(this::suggestAllTagIds).executes(this::delete)))
                .then(literal("grant").requires(checkPermission("kaituotags.command.grant")).then(argument("player", StringArgumentType.word()).suggests(this::suggestAllPlayerNames).then(argument("id", StringArgumentType.word()).suggests(this::suggestAllTagIds).executes(this::grant))))
                .then(literal("revoke").requires(checkPermission("kaituotags.command.revoke")).then(argument("player", StringArgumentType.word()).suggests(this::suggestAllPlayerNames).executes(this::revokeAll).then(argument("id", StringArgumentType.word()).suggests(this::suggestObtainedTagIds).executes(this::revokeOne))))
                .then(literal("assign").then(argument("id", StringArgumentType.word()).suggests(this::suggestObtainedTagIds).executes(this::assignSelf).then(argument("player", StringArgumentType.word()).requires(checkPermission("kaituotags.command.assign")).suggests(this::suggestAllPlayerNames).executes(this::assignPlayer))))
                .then(literal("unassign").executes(this::unassignSelf).then(argument("player", StringArgumentType.word()).requires(checkPermission("kaituotags.command.unassign")).suggests(this::suggestAllPlayerNames).executes(this::unassignPlayer))));
    }

    private LiteralArgumentBuilder<S> literal(String name) {
        return LiteralArgumentBuilder.literal(name);
    }

    private RequiredArgumentBuilder<S, ?> argument(String name, ArgumentType<?> type) {
        return RequiredArgumentBuilder.argument(name, type);
    }

    private void send(S source, String message) {
        audience(source).sendMessage(MINI_MESSAGE.deserialize(message));
    }

    private Component component(String message) {
        return MINI_MESSAGE.deserialize(message);
    }

    private String plain(String value) {
        return MINI_MESSAGE.escapeTags(value);
    }


    private CommandSyntaxException error(String message) {
        return new SimpleCommandExceptionType(() -> message).create();
    }

    private <T> CompletableFuture<Suggestions> suggest(Iterable<T> values, SuggestionsBuilder builder, Function<T, String> name, Function<T, String> tooltip) {
        String prefix = builder.getRemaining().toLowerCase(Locale.ROOT);
        for (T value : values) {
            String suggestion = name.apply(value);
            if (suggestion.toLowerCase(Locale.ROOT).contains(prefix))
                builder.suggest(suggestion, commandTooltip(component(tooltip.apply(value))));
        }
        return builder.buildFuture();
    }

    private CompletableFuture<Suggestions> suggestAllTagIds(CommandContext<S> context, SuggestionsBuilder builder) {
        return suggest(config.tags.entrySet(), builder, Map.Entry::getKey, entry -> entry.getValue().prefix);
    }

    private CompletableFuture<Suggestions> suggestObtainedTagIds(CommandContext<S> context, SuggestionsBuilder builder) {
        S source = context.getSource();
        Optional<UUID> player = playerId(source);
        if (isOperator(source) || player.isEmpty()) return suggestAllTagIds(context, builder);
        return loadUser(player.orElseThrow())
                .thenCompose(user -> suggest(TagOwnership.obtained(user, config.tags).entrySet(), builder, Map.Entry::getKey, e -> e.getValue().prefix));
    }

    private CompletableFuture<Suggestions> suggestAllPlayerNames(CommandContext<S> context, SuggestionsBuilder builder) {
        return suggest(playerNames(context.getSource()), builder, Function.identity(), ignored -> "");
    }

    private int ui(CommandContext<S> context) {
        S source = context.getSource();
        Optional<UUID> player = playerId(source);
        if (player.isEmpty()) return usage(context);
        loadUser(player.orElseThrow())
                .thenAcceptAsync(user -> dialogs.showTagSelector(player.orElseThrow(), Map.copyOf(TagOwnership.obtained(user, config.tags))), mainThreadExecutor())
                .exceptionally(failure -> {
                    logger.error("Failed to open tag selector for {}", player.orElseThrow(), failure);
                    mainThreadExecutor().execute(() -> send(source, "<red>Failed to open tag selector; see the server log for details."));
                    return null;
                });
        return Command.SINGLE_SUCCESS;
    }

    private int usage(CommandContext<S> context) {
        S source = context.getSource();
        send(source, "<aqua>Usage:");
        send(source, "<aqua>/tags");
        send(source, "<aqua>/tags list");
        if (checkPermission("kaituotags.command.listall").test(source)) send(source, "<aqua>/tags listall");
        if (checkPermission("kaituotags.command.reload").test(source)) send(source, "<aqua>/tags reload");
        if (checkPermission("kaituotags.command.create").test(source))
            send(source, "<aqua>/tags create <id> <format> [description]");
        if (checkPermission("kaituotags.command.delete").test(source)) send(source, "<aqua>/tags delete <id>");
        if (checkPermission("kaituotags.command.grant").test(source)) send(source, "<aqua>/tags grant <player> <id>");
        if (checkPermission("kaituotags.command.revoke").test(source)) send(source, "<aqua>/tags revoke <player> [id]");
        send(source, "<aqua>/tags assign <id> [player]");
        send(source, "<aqua>/tags unassign [player]");
        return Command.SINGLE_SUCCESS;
    }

    private int list(CommandContext<S> context) throws CommandSyntaxException {
        S source = context.getSource();
        Optional<UUID> player = playerId(source);
        if (player.isEmpty()) throw error("The list command can only be run by a player!");
        loadUser(player.orElseThrow()).whenCompleteAsync((user, failure) -> {
            if (user == null || failure != null) {
                send(source, "<red>The list command can only be run by a player!");
                return;
            }
            Map<String, Tag> tags = TagOwnership.obtained(user, config.tags);
            if (tags.isEmpty()) {
                send(source, "You have no obtained tags");
                return;
            }
            send(source, "All tags obtained:");
            tags.forEach((id, tag) -> send(source, preview(id, tag)));
        }, mainThreadExecutor());
        return Command.SINGLE_SUCCESS;
    }

    private int listAll(CommandContext<S> context) {
        S source = context.getSource();
        Optional<UUID> player = playerId(source);
        if (player.isPresent()) {
            dialogs.showAllTags(player.orElseThrow(), Map.copyOf(config.tags));
        } else {
            send(source, "All tags registered:");
            config.tags.forEach((id, tag) -> send(source, preview(id, tag)));
        }
        return config.tags.size();
    }

    private int reload(CommandContext<S> context) {
        S source = context.getSource();
        config.reloadAsync().whenCompleteAsync((newTags, failure) -> {
            if (failure != null) {
                logger.error("Failed to reload tags", failure);
                send(source, "<red>Failed to reload tags; see the server log for details.");
                return;
            }
            config.replace(newTags);
            send(source, "<yellow>Tags reloaded (loaded " + config.tags.size() + " tags)");
        }, mainThreadExecutor());
        return Command.SINGLE_SUCCESS;
    }

    private int createWithFormat(CommandContext<S> context) throws CommandSyntaxException {
        return create(context, null);
    }

    private int createWithFormatDesc(CommandContext<S> context) throws CommandSyntaxException {
        return create(context, StringArgumentType.getString(context, "description"));
    }

    private int create(CommandContext<S> context, String description) throws CommandSyntaxException {
        String id = StringArgumentType.getString(context, "id"), format = StringArgumentType.getString(context, "format");
        if (config.tags.putIfAbsent(id, new Tag(format, description)) != null) throw error("Tag " + id + " already exists");
        send(context.getSource(), "Successfully created tag " + format + (description == null ? "" : "<reset> (" + description + "<reset>)") + " with id " + plain(id));
        return Command.SINGLE_SUCCESS;
    }

    private int delete(CommandContext<S> context) throws CommandSyntaxException {
        String id = StringArgumentType.getString(context, "id");
        Tag removed = config.tags.remove(id);
        if (removed == null) throw error("No tag with id " + id + " exists");
        S source = context.getSource();
        CompletableFuture.allOf(namedWrites.pending(), writes.pending())
                .thenCompose(ignored -> removeDeletedPrefix(removed))
                .whenCompleteAsync((ignored, failure) -> {
                    if (failure != null) {
                        config.tags.putIfAbsent(id, removed);
                        logger.error("Failed to clean up prefixes for deleted tag {}", id, failure);
                        send(source, "<red>Prefix cleanup failed. Check the server log and retry deleting " + plain(id));
                        return;
                    }
                    send(source, "Successfully deleted tag " + removed.prefix + "<reset>, id " + plain(id));
                }, mainThreadExecutor());
        return Command.SINGLE_SUCCESS;
    }

    private CompletableFuture<Void> removeDeletedPrefix(Tag removed) {
        String value = TagText.serializePrefix(removed);
        // Existing assignments contain only the rendered prefix, not the tag ID.
        if (config.tags.values().stream().anyMatch(tag -> TagText.serializePrefix(tag).equals(value))) {
            logger.warn("Another tag has the same prefix. Leaving ambiguous assignments in place.");
            return CompletableFuture.completedFuture(null);
        }
        PrefixNode prefix = PrefixNode.builder(value, 10).build();
        return getUserManager().searchAll(NodeMatcher.key(prefix)).thenCompose(matches -> {
            // Process one user at a time so a popular tag cannot flood the storage executor.
            CompletableFuture<Void> cleanup = CompletableFuture.completedFuture(null);
            for (var entry : matches.entrySet()) {
                if (!entry.getValue().contains(prefix)) continue;
                UUID id = entry.getKey();
                cleanup = cleanup.thenCompose(ignored -> writes.submit(id, () -> removeIfAssigned(id, prefix)));
            }
            return cleanup;
        });
    }

    private CompletableFuture<Void> removeIfAssigned(UUID id, PrefixNode prefix) {
        return loadUser(id).thenCompose(user -> {
            // The player may have switched tags since the search.
            if (!user.data().toCollection().contains(prefix)) return CompletableFuture.completedFuture(null);
            user.data().remove(prefix);
            return saveAndNotify(user);
        });
    }

    private int grant(CommandContext<S> context) throws CommandSyntaxException {
        String player = StringArgumentType.getString(context, "player");
        String id = requiredTag(context);
        Tag tag = config.tags.get(id);
        modifyOfflineUser(context.getSource(), player, user -> {
            if (config.tags.get(id) != tag) throw new IllegalStateException("Tag changed before grant: " + id);
            user.data().add(PermissionNode.builder(TagOwnership.PERMISSION + id).build());
        }, name -> "Successfully granted tag " + tag.prefix + "<reset> to " + plain(name));
        return Command.SINGLE_SUCCESS;
    }

    private int revokeAll(CommandContext<S> context) {
        String player = StringArgumentType.getString(context, "player");
        modifyOfflineUser(context.getSource(), player, user -> revoke(user, null),
                name -> "Successfully revoked all tags granted to " + plain(name));
        return Command.SINGLE_SUCCESS;
    }

    private int revokeOne(CommandContext<S> context) throws CommandSyntaxException {
        String player = StringArgumentType.getString(context, "player"), id = requiredTag(context);
        modifyOfflineUser(context.getSource(), player, user -> revoke(user, id),
                name -> "Successfully revoked tag " + plain(id) + " from " + plain(name));
        return Command.SINGLE_SUCCESS;
    }

    private void revoke(User user, String id) {
        Set<String> revoked = new HashSet<>();
        for (var node : List.copyOf(user.data().toCollection())) {
            if (!(node instanceof PermissionNode permission) || !permission.getValue() || !TagOwnership.isTag(permission)) continue;
            if (id != null && (!TagOwnership.matches(permission, id)
                    || (!permission.getContexts().isEmpty() && !TagOwnership.legacyGrant(permission)))) continue;
            user.data().remove(permission);
            revoked.add(id == null ? TagOwnership.id(permission) : id);
        }
        if (revoked.isEmpty()) return;
        Map<String, Tag> remaining = TagOwnership.obtained(user, config.tags);
        Set<String> retained = new HashSet<>();
        remaining.values().forEach(tag -> retained.add(TagText.serializePrefix(tag)));
        for (String removed : revoked) {
            Tag tag = config.tags.get(removed);
            if (tag == null) continue;
            String value = TagText.serializePrefix(tag);
            if (retained.contains(value)) continue;
            PrefixNode prefix = PrefixNode.builder(value, 10).build();
            if (user.data().toCollection().contains(prefix)) user.data().remove(prefix);
        }
    }

    private int assignSelf(CommandContext<S> context) throws CommandSyntaxException {
        S source = context.getSource();
        String id = requiredTag(context);
        Optional<UUID> player = playerId(source);
        if (player.isEmpty()) throw error("The assign command without an assignee can only be run by a player!");
        report(source, modifyUser(player.orElseThrow(),
                user -> ownsTag(user, id) || isOperator(source), user -> assign(user, id),
                "Successfully assigned tag " + plain(id) + " to you", "<red>You don't have the tag " + plain(id)));
        return Command.SINGLE_SUCCESS;
    }

    private int assignPlayer(CommandContext<S> context) throws CommandSyntaxException {
        S source = context.getSource();
        String id = requiredTag(context), player = StringArgumentType.getString(context, "player");
        modifyNamedUser(source, player,
                user -> ownsTag(user, id) || isOperator(source), user -> assign(user, id),
                "Successfully assigned tag " + plain(id) + " to " + plain(player),
                "<red>The specified player doesn't have the tag " + plain(id));
        return Command.SINGLE_SUCCESS;
    }

    private int unassignSelf(CommandContext<S> context) throws CommandSyntaxException {
        Optional<UUID> player = playerId(context.getSource());
        if (player.isEmpty()) throw error("The unassign command without an assignee can only be run by a player");
        report(context.getSource(), modifyUser(player.orElseThrow(),
                user -> true, this::clearAssignedTag, "Successfully unassigned all your tags", ""));
        return Command.SINGLE_SUCCESS;
    }

    private int unassignPlayer(CommandContext<S> context) {
        String player = StringArgumentType.getString(context, "player");
        modifyOfflineUser(context.getSource(), player, this::clearAssignedTag, name -> "Successfully unassigned all tags from " + plain(name));
        return Command.SINGLE_SUCCESS;
    }

    private String requiredTag(CommandContext<S> context) throws CommandSyntaxException {
        String id = StringArgumentType.getString(context, "id");
        if (!config.tags.containsKey(id)) throw error("Tag " + id + " not found");
        return id;
    }

    private UserManager getUserManager() {
        return LuckPermsProvider.get().getUserManager();
    }

    private CompletableFuture<User> loadUser(UUID id) {
        UserManager users = getUserManager();
        User loaded = users.getUser(id);
        return loaded == null ? users.loadUser(id) : CompletableFuture.completedFuture(loaded);
    }

    private CompletableFuture<UUID> lookupPlayer(String name) {
        UserManager users = getUserManager();
        User loaded = users.getUser(name);
        return loaded == null ? users.lookupUniqueId(name) : CompletableFuture.completedFuture(loaded.getUniqueId());
    }

    private boolean ownsTag(User user, String id) {
        return TagOwnership.obtained(user, config.tags).containsKey(id);
    }

    private void assign(User user, String id) {
        Tag tag = Objects.requireNonNull(config.tags.get(id), "Tag deleted before assignment");
        PrefixNode prefix = PrefixNode.builder(TagText.serializePrefix(tag), 10).build();
        clearAssignedTag(user);
        user.data().add(prefix);
    }

    private void clearAssignedTag(User user) {
        user.data().clear(node -> node.getType() == NodeType.PREFIX && ((PrefixNode) node).getPriority() >= 10);
    }

    private CompletableFuture<Void> saveAndNotify(User user) {
        return getUserManager().saveUser(user).thenRun(() -> {
            try {
                LuckPermsProvider.get().getMessagingService().ifPresent(service -> service.pushUserUpdate(user));
            } catch (RuntimeException failure) {
                logger.warn("Saved tags but could not broadcast the LuckPerms user update", failure);
            }
        });
    }

    private void modifyOfflineUser(S source, String name, Consumer<User> change, Function<String, String> success) {
        modifyNamedUser(source, name, user -> true, change, success.apply(name), "");
    }

    private void modifyNamedUser(S source, String name, Predicate<User> allowed,
                                 Consumer<User> change, String success, String denied) {
        // Preserve submission order even when an offline name needs an asynchronous UUID lookup.
        report(source, namedWrites.submit(name.toLowerCase(Locale.ROOT), () -> lookupPlayer(name)
                .thenCompose(id -> modifyUser(id, allowed, change, success, denied))));
    }

    private CompletableFuture<String> modifyUser(UUID id, Predicate<User> allowed,
                                                  Consumer<User> change, String success, String denied) {
        if (id == null) return CompletableFuture.completedFuture("<red>Player not found in LuckPerms");
        return writes.submit(id, () -> loadUser(id).thenComposeAsync(user -> {
            if (!allowed.test(user)) return CompletableFuture.completedFuture(denied);
            change.accept(user);
            return saveAndNotify(user).thenApply(ignored -> success);
        }, mainThreadExecutor()));
    }

    private void report(S source, CompletableFuture<String> result) {
        result.whenCompleteAsync((message, failure) -> {
            if (failure != null) {
                logger.error("An exception occurred when modifying a LuckPerms user", failure);
                send(source, "<red>Failed to update tags in LuckPerms. Check the server log.");
            } else send(source, message);
        }, mainThreadExecutor());
    }

    private String preview(String id, Tag tag) {
        String description = tag.description == null || tag.description.isBlank() ? "" : "<reset> (" + tag.description + "<reset>)";
        return plain(id) + "<reset>: " + tag.prefix + description;
    }
}
