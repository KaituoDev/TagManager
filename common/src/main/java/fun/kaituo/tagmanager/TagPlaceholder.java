package fun.kaituo.tagmanager;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.jspecify.annotations.Nullable;

import java.util.Locale;
import java.util.regex.Pattern;

/** The four public placeholder names and their common rendering rules. */
public enum TagPlaceholder {
    ID, MINIMESSAGE, LEGACY_PREFIX, LEGACY_DESCRIPTION;

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&').hexColors().build();
    private static final Pattern HEX = Pattern.compile("&#([0-9a-fA-F]{6})");

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** PlaceholderAPI accepts strings, including serialized MiniMessage markup. */
    public String text(@Nullable CurrentTag current, boolean bracedHex) {
        if (current == null) return "";
        Tag tag = current.tag();
        return switch (this) {
            case ID -> current.id();
            case MINIMESSAGE -> TagText.serializePrefix(tag);
            case LEGACY_PREFIX -> legacy(tag.display(), bracedHex);
            case LEGACY_DESCRIPTION -> tag.description == null ? ""
                    : legacy(TagText.miniMessage().deserialize(tag.description), bracedHex);
        };
    }

    /** Fabric supports native styled text, including hover events. Legacy strings remain literal. */
    public Component component(@Nullable CurrentTag current, boolean bracedHex) {
        if (current == null) return Component.empty();
        return this == MINIMESSAGE ? current.tag().display() : Component.text(text(current, bracedHex));
    }

    private static String legacy(Component component, boolean bracedHex) {
        return HEX.matcher(LEGACY.serialize(component)).replaceAll(match -> {
            String hex = "#" + match.group(1).toUpperCase(Locale.ROOT);
            return bracedHex ? "&{" + hex + "}" : "&" + hex;
        });
    }
}
