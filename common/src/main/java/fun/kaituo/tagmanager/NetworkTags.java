package fun.kaituo.tagmanager;

import com.google.gson.JsonParseException;
import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/** Backend cache of the current display for each connected player. */
public final class NetworkTags implements Function<UUID, CurrentTag> {
    public static final String CHANNEL = "tag-manager:current";
    private final ConcurrentHashMap<UUID, CurrentTag> current = new ConcurrentHashMap<>();

    private record Update(UUID player, @Nullable CurrentTag selection) {}

    public static byte[] encode(UUID player, @Nullable CurrentTag selection) {
        return TagsMap.GSON.toJson(new Update(player, selection)).getBytes(StandardCharsets.UTF_8);
    }

    public boolean receive(UUID carrier, byte[] payload) {
        try {
            Update update = TagsMap.GSON.fromJson(new String(payload, StandardCharsets.UTF_8), Update.class);
            if (update == null || !carrier.equals(update.player())) return false;
            if (update.selection() == null) remove(carrier);
            else current.put(carrier, update.selection());
            return true;
        } catch (JsonParseException | IllegalArgumentException | NullPointerException exception) {
            return false;
        }
    }

    public void remove(UUID player) {
        current.remove(player);
    }

    @Override public @Nullable CurrentTag apply(UUID player) {
        return current.get(player);
    }
}
