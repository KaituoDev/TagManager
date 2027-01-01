package fun.kaituo.tagmanager;

import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.model.user.User;
import net.luckperms.api.node.types.MetaNode;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.UUID;

/** Only the selected ID is persisted. Display text always comes from the current catalog. */
public record CurrentTag(String id, Tag tag) {
    static final String META_KEY = "kaituotags.current";

    public CurrentTag {
        Objects.requireNonNull(id);
        Objects.requireNonNull(tag);
    }

    /** Placeholder requests must never cause a database load. */
    public static @Nullable CurrentTag lookup(UUID player, TagsMap catalog) {
        User user = LuckPermsProvider.get().getUserManager().getUser(player);
        if (user == null) return null;
        String id = selectedId(user);
        Tag tag = id == null ? null : catalog.tags.get(id);
        return tag == null ? null : new CurrentTag(id, tag);
    }

    static @Nullable String selectedId(User user) {
        for (var node : user.data().toCollection()) {
            if (node instanceof MetaNode meta && isSelection(meta) && meta.getValue() && !meta.hasExpired()) {
                return meta.getMetaValue();
            }
        }
        return null;
    }

    private static boolean isSelection(MetaNode node) {
        return META_KEY.equals(node.getMetaKey()) && node.getContexts().isEmpty();
    }

    static MetaNode node(String id) {
        return MetaNode.builder(META_KEY, id).build();
    }

    static void clear(User user) {
        user.data().clear(node -> node instanceof MetaNode meta && isSelection(meta));
    }

    static void assign(User user, String id) {
        MetaNode selected = node(id);
        clear(user);
        user.data().add(selected);
    }
}
