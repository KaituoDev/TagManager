package fun.kaituo.tagmanager.fabric;

import eu.pb4.placeholders.api.PlaceholderResult;
import eu.pb4.placeholders.api.Placeholders;
import fun.kaituo.tagmanager.CurrentTag;
import fun.kaituo.tagmanager.TagPlaceholder;
import net.kyori.adventure.platform.modcommon.MinecraftServerAudiences;
import net.minecraft.resources.Identifier;

import java.util.UUID;
import java.util.function.Function;

final class TagPlaceholders {
    private TagPlaceholders() {}

    static void register(Function<UUID, CurrentTag> lookup, boolean bracedHex) {
        for (TagPlaceholder field : TagPlaceholder.values()) {
            Identifier id = Identifier.fromNamespaceAndPath("tagmanager", field.key());
            Placeholders.registerServer(id, (context, argument) -> {
                if (context.gameProfile() == null) return PlaceholderResult.value("");
                CurrentTag current = lookup.apply(context.gameProfile().id());
                if (current == null) return PlaceholderResult.value("");
                return PlaceholderResult.value(MinecraftServerAudiences.of(context.server())
                        .nonWrappingSerializer().serialize(field.component(current, bracedHex)));
            });
        }
    }
}
