package fun.kaituo.tagmanager.paper;

import fun.kaituo.tagmanager.CurrentTag;
import fun.kaituo.tagmanager.TagPlaceholder;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

import java.util.UUID;
import java.util.function.Function;

/** Only loaded when PlaceholderAPI is installed. Shared by both Paper builds. */
final class TagExpansion extends PlaceholderExpansion {
    private final boolean bracedHex;
    private final String version;
    private final Function<UUID, CurrentTag> lookup;

    TagExpansion(String version, Function<UUID, CurrentTag> lookup, boolean bracedHex) {
        this.bracedHex = bracedHex;
        this.version = version;
        this.lookup = lookup;
    }

    @Override public String getIdentifier() { return "tagmanager"; }
    @Override public String getAuthor() { return "LeChocolatChaud"; }
    @Override public String getVersion() { return version; }
    @Override public boolean persist() { return true; }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        for (TagPlaceholder field : TagPlaceholder.values()) {
            if (field.key().equalsIgnoreCase(params)) {
                return field.text(player == null ? null : lookup.apply(player.getUniqueId()), bracedHex);
            }
        }
        return null;
    }
}
