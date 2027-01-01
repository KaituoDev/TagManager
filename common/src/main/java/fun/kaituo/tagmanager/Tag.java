package fun.kaituo.tagmanager;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.HoverEvent;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

public class Tag {
    @NonNull
    public final String prefix;
    @Nullable
    public final String description;

    private transient volatile Component display;

    public Component display() {
        Component result = display;
        if (result == null) {
            result = TagText.miniMessage().deserialize(prefix);
            if (description != null) {
                result = Component.empty().hoverEvent(HoverEvent.showText(TagText.miniMessage().deserialize(description)))
                        .append(result.hoverEvent(null));
            }
            display = result;
        }
        return result;
    }

    public Tag(@NonNull String prefix, @Nullable String description) {
        this.prefix = TagText.convertLegacyCodes(prefix);
        this.description = description == null ? null : TagText.convertLegacyCodes(description);
    }
}
