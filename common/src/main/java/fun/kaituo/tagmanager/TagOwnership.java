package fun.kaituo.tagmanager;

import net.luckperms.api.context.DefaultContextKeys;
import net.luckperms.api.model.user.User;
import net.luckperms.api.node.NodeType;
import net.luckperms.api.node.types.PermissionNode;
import net.luckperms.api.util.Tristate;

import java.util.LinkedHashMap;
import java.util.Map;

final class TagOwnership {
    static final String PERMISSION = "kaituotags.tag.";

    private TagOwnership() {}

    static boolean isTag(PermissionNode node) {
        String key = node.getPermission();
        return key.startsWith(PERMISSION) || key.startsWith("eternaltags.tag.") || key.startsWith("deluxetags.tag.");
    }

    static boolean matches(PermissionNode node, String id) {
        String key = node.getPermission();
        return key.equalsIgnoreCase(PERMISSION + id) || key.equalsIgnoreCase("eternaltags.tag." + id)
                || key.equalsIgnoreCase("deluxetags.tag." + id);
    }

    static String id(PermissionNode node) {
        String[] parts = node.getPermission().split("\\.");
        return parts.length == 0 ? null : parts[parts.length - 1];
    }

    static boolean legacyGrant(PermissionNode node) {
        return node.getPermission().startsWith(PERMISSION) && node.getContexts().size() == 1
                && node.getContexts().contains(DefaultContextKeys.SERVER_KEY, "global");
    }

    static Map<String, Tag> obtained(User user, Map<String, Tag> tags) {
        Map<String, Tag> result = new LinkedHashMap<>();
        if (tags.isEmpty()) return result;
        var options = user.getQueryOptions();
        var permissions = user.getCachedData().getPermissionData(options);
        for (PermissionNode node : user.resolveInheritedNodes(NodeType.PERMISSION, options)) {
            if (!isTag(node) || !node.getValue() || node.hasExpired() || !options.satisfies(node.getContexts())) continue;
            String id = id(node);
            Tag tag = tags.get(id);
            if (tag == null || permissions.checkPermission(node.getPermission()) != Tristate.TRUE) continue;
            if (!node.getPermission().startsWith(PERMISSION)
                    && permissions.checkPermission(PERMISSION + id) == Tristate.FALSE) continue;
            result.put(id, tag);
        }
        // Older versions wrote direct grants with a literal server=global context.
        // Only accept that exact legacy shape when no active rule overrides it.
        for (PermissionNode node : user.getNodes(NodeType.PERMISSION)) {
            if (!node.getValue() || node.hasExpired() || !legacyGrant(node)) continue;
            String id = id(node);
            Tag tag = tags.get(id);
            if (tag != null && permissions.checkPermission(node.getPermission()) == Tristate.UNDEFINED) {
                result.put(id, tag);
            }
        }
        return result;
    }
}
