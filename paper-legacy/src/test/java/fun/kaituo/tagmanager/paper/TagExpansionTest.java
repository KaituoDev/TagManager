package fun.kaituo.tagmanager.paper;

import fun.kaituo.tagmanager.CurrentTag;
import fun.kaituo.tagmanager.Tag;
import org.bukkit.OfflinePlayer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class TagExpansionTest {
    @Test
    void exposesExactlyTheFourTagFields() {
        OfflinePlayer player = mock(OfflinePlayer.class);
        CurrentTag vip = new CurrentTag("vip", new Tag("<green>VIP</green>", "<red>Info</red>"));
        TagExpansion expansion = new TagExpansion("test", id -> vip, false);
        assertTrue(expansion.persist());
        assertEquals("tagmanager", expansion.getIdentifier());
        assertEquals("vip", expansion.onRequest(player, "id"));
        assertEquals("<hover:show_text:'<red>Info</red>'><green>VIP</green></hover>", expansion.onRequest(player, "minimessage"));
        assertEquals("&aVIP", expansion.onRequest(player, "legacy_prefix"));
        assertEquals("&cInfo", expansion.onRequest(player, "legacy_description"));
        assertEquals("", expansion.onRequest(null, "id"));
        assertNull(expansion.onRequest(player, "unknown"));
    }
}
