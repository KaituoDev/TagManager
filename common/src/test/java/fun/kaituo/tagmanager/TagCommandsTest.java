package fun.kaituo.tagmanager;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.Message;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.cacheddata.CachedDataManager;
import net.luckperms.api.cacheddata.CachedPermissionData;
import net.luckperms.api.context.ImmutableContextSet;
import net.luckperms.api.messaging.MessagingService;
import net.luckperms.api.model.data.NodeMap;
import net.luckperms.api.model.user.User;
import net.luckperms.api.model.user.UserManager;
import net.luckperms.api.node.NodeBuilderRegistry;
import net.luckperms.api.node.NodeType;
import net.luckperms.api.node.matcher.NodeMatcher;
import net.luckperms.api.node.matcher.NodeMatcherFactory;
import net.luckperms.api.node.types.PermissionNode;
import net.luckperms.api.node.types.MetaNode;
import net.luckperms.api.node.types.PrefixNode;
import net.luckperms.api.query.QueryOptions;
import net.luckperms.api.util.Tristate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TagCommandsTest {
    private final UUID playerId = UUID.randomUUID();
    private final List<TagDialogRequest> requests = new ArrayList<>();
    private final List<Component> messages = new ArrayList<>();
    private final List<Throwable> failures = new ArrayList<>();
    private CompletableFuture<User> loadedUser;
    private CompletableFuture<Void> saved = CompletableFuture.completedFuture(null);
    private final List<String> events = new ArrayList<>();
    private Optional<MessagingService> messaging = Optional.empty();
    private Field providerInstance;
    private Object previousProvider;
    private Logger logger;
    private final UserManager users = mock(UserManager.class);
    private final LuckPerms api = mock(LuckPerms.class);
    private final User user = mock(User.class);
    private final NodeMap data = mock(NodeMap.class);
    private final QueryOptions active = mock(QueryOptions.class);
    private final CachedPermissionData permissions = mock(CachedPermissionData.class);
    private final TagsMap tags = new TagsMap(new File("unused-tags.json"), new HashMap<>(), null);
    private final CommandDispatcher<Object> commands = new CommandDispatcher<>();

    @BeforeEach
    void setUp() throws ReflectiveOperationException {
        loadedUser = new CompletableFuture<>();
        when(users.loadUser(playerId)).thenReturn(loadedUser);
        when(users.lookupUniqueId("TestPlayer")).thenReturn(CompletableFuture.completedFuture(playerId));
        when(users.saveUser(user)).thenAnswer(call -> {
            events.add("save");
            return saved;
        });
        when(api.getUserManager()).thenReturn(users);
        when(api.getMessagingService()).thenAnswer(call -> messaging);
        when(user.data()).thenReturn(data);
        when(user.getQueryOptions()).thenReturn(active);
        CachedDataManager cache = mock(CachedDataManager.class);
        when(user.getCachedData()).thenReturn(cache);
        when(cache.getPermissionData(active)).thenReturn(permissions);
        when(permissions.checkPermission(anyString())).thenReturn(Tristate.UNDEFINED);
        providerInstance = LuckPermsProvider.class.getDeclaredField("instance");
        providerInstance.setAccessible(true);
        previousProvider = providerInstance.get(null);
        providerInstance.set(null, api);
        logger = stub(Logger.class, (proxy, method, args) -> {
            if (method.getName().equals("warn")) return null;
            if (method.getName().equals("error")) {
                failures.add((Throwable) args[args.length - 1]);
                return null;
            }
            throw new AssertionError(method);
        });
        tags.tags.put("vip", new Tag("VIP", null));
        new TestCommands(tags, requests::add).register(commands);
    }

    @AfterEach
    void restoreProvider() throws IllegalAccessException {
        providerInstance.set(null, previousProvider);
    }

    @Test
    void opensSelectorWhenUserFinishesLoading() throws Exception {
        runTags(requests::add);
        assertTrue(requests.isEmpty());

        loadedUser.complete(user);

        assertEquals(1, requests.size());
        assertEquals(TagDialogRequest.Type.TAG_SELECTOR, requests.getFirst().type());
        assertEquals(playerId, requests.getFirst().playerId());
        assertTrue(failures.isEmpty());
        assertTrue(messages.isEmpty());
    }

    @Test
    void reportsMissingRendererDependency() throws Exception {
        NoClassDefFoundError missingBridge = new NoClassDefFoundError("MinecraftServerAudiences");
        runTags(request -> { throw missingBridge; });

        loadedUser.complete(user);

        assertFailureReported(missingBridge);
    }

    @Test
    void reportsUserLoadFailure() throws Exception {
        runTags(requests::add);
        RuntimeException loadFailure = new RuntimeException("LuckPerms storage unavailable");

        loadedUser.completeExceptionally(loadFailure);

        assertTrue(requests.isEmpty());
        assertFailureReported(loadFailure);
    }

    @Test
    void listAllIncludesTagsThePlayerDoesNotOwn() throws Exception {
        HashMap<String, Tag> registered = new HashMap<>();
        registered.put("unowned", new Tag("<gold>Unowned</gold>", null));
        TagsMap tags = new TagsMap(new File("unused-tags.json"), registered, logger);
        CommandDispatcher<Object> dispatcher = new CommandDispatcher<>();
        new TestCommands(tags, requests::add).register(dispatcher);

        assertEquals(1, dispatcher.execute("tags listall", new Object()));

        assertEquals(1, requests.size());
        assertEquals(TagDialogRequest.Type.ALL_TAGS, requests.getFirst().type());
        assertEquals(registered, requests.getFirst().tags());
        assertFalse(loadedUser.isDone());
        assertTrue(failures.isEmpty());
    }

    @Test
    void ordinaryPlayerMustOmitTargetAndStillNeedsOwnership() throws Exception {
        HashMap<String, Tag> registered = new HashMap<>();
        registered.put("vip", new Tag("VIP", null));
        TagsMap tags = new TagsMap(new File("unused-tags.json"), registered, logger);
        CommandDispatcher<Object> dispatcher = new CommandDispatcher<>();
        new TestCommands(tags, requests::add) {
            protected Predicate<Object> checkPermission(String permission) { return source -> false; }
        }.register(dispatcher);
        Object player = new Object();
        loadedUser.complete(user);
        assertEquals(1, dispatcher.execute("tags assign vip", player));
        assertEquals("You don't have the tag vip",
                PlainTextComponentSerializer.plainText().serialize(messages.getLast()));
        assertEquals(1, dispatcher.execute("tags unassign", player));
        assertEquals("Successfully unassigned all your tags",
                PlainTextComponentSerializer.plainText().serialize(messages.getLast()));
        assertEquals(2, messages.size());
        assertEquals(List.of("save"), events);
        for (String target : List.of("TestPlayer", "Other")) {
            assertThrows(CommandSyntaxException.class, () -> dispatcher.execute("tags assign vip " + target, player));
            assertThrows(CommandSyntaxException.class, () -> dispatcher.execute("tags unassign " + target, player));
        }
    }

    @Test
    void broadcastsOnlyAfterSuccessfulSave() throws Exception {
        messaging = Optional.of(stub(MessagingService.class, (proxy, method, args) -> {
            assertEquals("pushUserUpdate", method.getName());
            assertSame(loadedUser.join(), args[0]);
            events.add("push");
            return null;
        }));
        loadedUser.complete(user);
        CommandDispatcher<Object> dispatcher = new CommandDispatcher<>();
        new TestCommands(new TagsMap(new File("unused-tags.json"), new HashMap<>(), logger), requests::add)
                .register(dispatcher);
        saved = new CompletableFuture<>();
        dispatcher.execute("tags unassign", new Object());
        assertEquals(List.of("save"), events);
        saved.complete(null);
        assertEquals(List.of("save", "push"), events);
        saved = CompletableFuture.failedFuture(new RuntimeException("save failed"));
        dispatcher.execute("tags unassign", new Object());
        assertEquals(List.of("save", "push", "save"), events);
        assertEquals(1, failures.size());
    }

    private PermissionNode grantNode() {
        PermissionNode grant = mock(PermissionNode.class);
        ImmutableContextSet contexts = mock(ImmutableContextSet.class);
        when(grant.getPermission()).thenReturn("kaituotags.tag.vip");
        when(grant.getValue()).thenReturn(true);
        when(grant.getContexts()).thenReturn(contexts);
        when(contexts.isEmpty()).thenReturn(true);
        when(active.satisfies(contexts)).thenReturn(true);
        return grant;
    }

    private MetaNode vipSelection() {
        NodeBuilderRegistry registry = mock(NodeBuilderRegistry.class);
        MetaNode.Builder builder = mock(MetaNode.Builder.class);
        MetaNode selection = mock(MetaNode.class);
        ImmutableContextSet contexts = mock(ImmutableContextSet.class);
        when(contexts.isEmpty()).thenReturn(true);
        when(selection.getContexts()).thenReturn(contexts);
        when(selection.getMetaKey()).thenReturn("kaituotags.current");
        when(selection.getMetaValue()).thenReturn("vip");
        when(selection.getValue()).thenReturn(true);
        when(api.getNodeBuilderRegistry()).thenReturn(registry);
        when(registry.forMeta()).thenReturn(builder);
        when(builder.key("kaituotags.current")).thenReturn(builder);
        when(builder.value("vip")).thenReturn(builder);
        when(builder.build()).thenReturn(selection);
        return selection;
    }

    @Test
    void selectionUsesEffectivePermissionsAndActiveContexts() throws Exception {
        loadedUser.complete(user);
        PermissionNode node = grantNode();
        when(user.resolveInheritedNodes(NodeType.PERMISSION, active)).thenReturn(List.of(node));
        when(permissions.checkPermission("kaituotags.tag.vip")).thenReturn(Tristate.TRUE);
        commands.execute("tags", this);
        assertEquals(Set.of("vip"), requests.getLast().tags().keySet());
        when(permissions.checkPermission("kaituotags.tag.vip")).thenReturn(Tristate.FALSE);
        commands.execute("tags assign vip", this);
        assertEquals("You don't have the tag vip", PlainTextComponentSerializer.plainText().serialize(messages.getLast()));
        when(permissions.checkPermission("kaituotags.tag.vip")).thenReturn(Tristate.TRUE);
        when(active.satisfies(node.getContexts())).thenReturn(false);
        commands.execute("tags", this);
        assertTrue(requests.getLast().tags().isEmpty());
        when(active.satisfies(node.getContexts())).thenReturn(true);
        when(node.getValue()).thenReturn(false);
        commands.execute("tags", this);
        assertTrue(requests.getLast().tags().isEmpty());
        assertTrue(events.isEmpty());
    }

    @Test
    void legacyGlobalGrantDoesNotOverrideAnActiveDenial() {
        PermissionNode grant = grantNode();
        var contexts = grant.getContexts();
        when(contexts.size()).thenReturn(1);
        when(contexts.contains("server", "global")).thenReturn(true);
        when(user.getNodes(NodeType.PERMISSION)).thenReturn(List.of(grant));
        assertTrue(TagOwnership.obtained(user, tags.tags).containsKey("vip"));
        when(permissions.checkPermission("kaituotags.tag.vip")).thenReturn(Tristate.FALSE);
        assertTrue(TagOwnership.obtained(user, tags.tags).isEmpty());
    }

    @Test
    void revokeRemovesOnlyTheLostAssignmentAndPreservesDenials() throws Exception {
        loadedUser.complete(user);
        PermissionNode grant = grantNode();
        PermissionNode denied = grantNode();
        when(denied.getValue()).thenReturn(false);
        MetaNode selection = vipSelection();
        when(data.toCollection()).thenReturn(List.of(grant, denied, selection));
        commands.execute("tags revoke TestPlayer vip", this);
        verify(data).remove(grant);
        verify(data).clear(any(Predicate.class));
        verify(data, never()).remove(denied);
        assertEquals(List.of("save"), events);
    }

    @Test
    void revokeAllKeepsAnAssignmentStillGrantedByAGroup() throws Exception {
        loadedUser.complete(user);
        PermissionNode grant = grantNode();
        PermissionNode inherited = grantNode();
        MetaNode selection = vipSelection();
        when(data.toCollection()).thenReturn(List.of(grant, selection));
        when(user.resolveInheritedNodes(NodeType.PERMISSION, active)).thenReturn(List.of(inherited));
        when(permissions.checkPermission("kaituotags.tag.vip")).thenReturn(Tristate.TRUE);
        commands.execute("tags revoke TestPlayer", this);
        verify(data).remove(grant);
        verify(data, never()).clear(any(Predicate.class));
        assertEquals(List.of("save"), events);
    }

    @Test
    @SuppressWarnings("unchecked")
    void deleteRequiresDeletePermissionAndCleansStoredId() throws Exception {
        CommandDispatcher<Object> createOnly = new CommandDispatcher<>();
        new TestCommands(tags, requests::add) {
            protected Predicate<Object> checkPermission(String permission) {
                return source -> permission.equals("kaituotags.command.create");
            }
        }.register(createOnly);
        assertThrows(CommandSyntaxException.class, () -> createOnly.execute("tags delete vip", this));
        MetaNode selection = vipSelection();
        NodeMatcherFactory factory = mock(NodeMatcherFactory.class);
        NodeMatcher<MetaNode> matcher = mock(NodeMatcher.class);
        when(api.getNodeMatcherFactory()).thenReturn(factory);
        when(factory.key(selection)).thenReturn(matcher);
        when(users.searchAll(matcher)).thenReturn(CompletableFuture.completedFuture(Map.of(playerId, List.of(selection))));
        when(data.toCollection()).thenReturn(List.of(selection));
        tags.tags.put("second", new Tag("VIP", null));
        commands.execute("tags delete vip", this);
        assertTrue(messages.isEmpty());
        loadedUser.complete(user);
        verify(data).remove(selection);
        assertFalse(tags.tags.containsKey("vip"));
        assertEquals(List.of("save"), events);
    }

    @Test
    void laterCommandWaitsForSaveAndRecoversFromFailure() throws Exception {
        loadedUser.complete(user);
        PermissionNode grant = grantNode();
        MetaNode selection = vipSelection();
        when(user.resolveInheritedNodes(NodeType.PERMISSION, active)).thenReturn(List.of(grant));
        when(permissions.checkPermission("kaituotags.tag.vip")).thenReturn(Tristate.TRUE);
        CompletableFuture<Void> first = new CompletableFuture<>();
        saved = first;
        commands.execute("tags assign vip", this);
        commands.execute("tags unassign", this);
        verify(data).add(selection);
        assertEquals(List.of("save"), events);
        saved = CompletableFuture.completedFuture(null);
        first.completeExceptionally(new RuntimeException("unavailable"));
        assertEquals(List.of("save", "save"), events);
        assertEquals(1, failures.size());
    }

    @Test
    void namedCommandsAreOrderedBeforeOfflineLookup() throws Exception {
        loadedUser.complete(user);
        CompletableFuture<UUID> lookup = new CompletableFuture<>();
        when(users.lookupUniqueId("TestPlayer")).thenReturn(lookup);
        when(users.lookupUniqueId("testplayer")).thenReturn(CompletableFuture.completedFuture(playerId));
        commands.execute("tags unassign TestPlayer", this);
        commands.execute("tags unassign testplayer", this);
        verify(users, never()).lookupUniqueId("testplayer");
        assertTrue(events.isEmpty());
        lookup.complete(playerId);
        assertEquals(List.of("save", "save"), events);
    }

    @Test
    void databaseSearchFailureRestoresTagForRetry() throws Exception {
        MetaNode selection = vipSelection();
        NodeMatcherFactory factory = mock(NodeMatcherFactory.class);
        when(api.getNodeMatcherFactory()).thenReturn(factory);
        when(factory.key(selection)).thenThrow(new IllegalStateException("search unavailable"));
        commands.execute("tags delete vip", this);
        assertTrue(tags.tags.containsKey("vip"));
        assertEquals(1, failures.size());
        assertTrue(events.isEmpty());
    }

    @Test
    void sharedDisplayDoesNotPreserveRevokedId() throws Exception {
        loadedUser.complete(user);
        tags.tags.put("second", new Tag("VIP", null));
        PermissionNode grant = grantNode();
        PermissionNode other = grantNode();
        when(other.getPermission()).thenReturn("kaituotags.tag.second");
        when(permissions.checkPermission("kaituotags.tag.second")).thenReturn(Tristate.TRUE);
        when(user.resolveInheritedNodes(NodeType.PERMISSION, active)).thenReturn(List.of(other));
        MetaNode selection = vipSelection();
        when(data.toCollection()).thenReturn(List.of(grant, selection));
        commands.execute("tags revoke TestPlayer vip", this);
        verify(data).clear(any(Predicate.class));
    }

    @Test
    void lookupTracksCatalogChangesWithoutLoadingOfflineUsers() {
        assertNull(CurrentTag.lookup(playerId, tags));
        verify(users, never()).loadUser(any(UUID.class));
        when(users.getUser(playerId)).thenReturn(user);
        MetaNode selection = vipSelection();
        when(data.toCollection()).thenReturn(List.of(selection));
        assertEquals("vip", CurrentTag.lookup(playerId, tags).id());
        tags.replace(Map.of("vip", new Tag("New", null)));
        assertEquals("New", CurrentTag.lookup(playerId, tags).tag().prefix);
        tags.replace(Map.of());
        assertNull(CurrentTag.lookup(playerId, tags));
    }

    @Test
    void unassignNeverTouchesPrefixOrOtherMetadata() throws Exception {
        loadedUser.complete(user);
        MetaNode selection = vipSelection();
        MetaNode unrelated = mock(MetaNode.class);
        PrefixNode prefix = mock(PrefixNode.class);
        doAnswer(call -> {
            Predicate<net.luckperms.api.node.Node> remove = call.getArgument(0);
            assertTrue(remove.test(selection));
            assertFalse(remove.test(prefix));
            assertFalse(remove.test(unrelated));
            return null;
        }).when(data).clear(any(Predicate.class));
        commands.execute("tags unassign", this);
        assertEquals(List.of("save"), events);
    }

    private void assertFailureReported(Throwable expected) {
        assertEquals(1, failures.size());
        Throwable cause = failures.getFirst();
        while (cause.getCause() != null) cause = cause.getCause();
        assertSame(expected, cause);
        assertEquals(1, messages.size());
        assertTrue(PlainTextComponentSerializer.plainText().serialize(messages.getFirst())
                .contains("Failed to open tag selector"));
    }

    private void runTags(TagDialogRenderer renderer) throws Exception {
        TagsMap tags = new TagsMap(new File("unused-tags.json"), new HashMap<>(), logger);
        CommandDispatcher<Object> dispatcher = new CommandDispatcher<>();
        new TestCommands(tags, renderer).register(dispatcher);
        assertEquals(1, dispatcher.execute("tags", new Object()));
    }

    private static <T> T stub(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }

    private class TestCommands extends TagCommands<Object> {
        TestCommands(TagsMap tags, TagDialogRenderer renderer) {
            super(tags, TagCommandsTest.this.logger, renderer);
        }

        protected Predicate<Object> checkPermission(String permission) { return source -> true; }
        protected Audience audience(Object source) {
            return new Audience() {
                @Override public void sendMessage(Component message) { messages.add(message); }
            };
        }
        protected Optional<UUID> playerId(Object source) { return Optional.of(playerId); }
        protected Optional<String> playerName(Object source) { return Optional.of("TestPlayer"); }
        protected boolean isOperator(Object source) { return false; }
        protected Collection<String> playerNames(Object source) { return List.of(); }
        protected Message commandTooltip(Component component) { return () -> ""; }
        protected Executor mainThreadExecutor() { return Runnable::run; }
    }
}
