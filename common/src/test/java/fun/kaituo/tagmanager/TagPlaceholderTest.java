package fun.kaituo.tagmanager;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TagPlaceholderTest {
    private final CurrentTag vip = new CurrentTag("vip", new Tag("<green>VIP</green>", "<#12abcd>Info</#12abcd>"));

    @Test
    void rendersFourFieldsWithIndependentLegacyColors() {
        assertEquals(4, TagPlaceholder.values().length);
        assertEquals("vip", TagPlaceholder.ID.text(vip, false));
        assertEquals("&aVIP", TagPlaceholder.LEGACY_PREFIX.text(vip, false));
        assertEquals("&#12ABCDInfo", TagPlaceholder.LEGACY_DESCRIPTION.text(vip, false));
        assertEquals("&{#12ABCD}Info", TagPlaceholder.LEGACY_DESCRIPTION.text(vip, true));
        assertEquals(TagText.serializePrefix(vip.tag()), TagPlaceholder.MINIMESSAGE.text(vip, false));
        assertNotNull(TagPlaceholder.MINIMESSAGE.component(vip, false).hoverEvent());
        assertNull(TagPlaceholder.LEGACY_PREFIX.component(vip, false).hoverEvent());
    }

    @Test
    void missingFieldsReturnEmptyText() {
        for (TagPlaceholder field : TagPlaceholder.values()) assertEquals("", field.text(null, false));
        assertEquals("", TagPlaceholder.LEGACY_DESCRIPTION.text(new CurrentTag("vip", new Tag("VIP", null)), false));
    }

    @Test
    void updatesOnlyTheCarrierAndEvictsOnUnassignAndDisconnect() {
        UUID carrier = UUID.randomUUID();
        NetworkTags cache = new NetworkTags();
        vip.tag().display();
        byte[] message = NetworkTags.encode(carrier, vip);
        assertFalse(cache.receive(UUID.randomUUID(), message));
        assertNull(cache.apply(carrier));
        assertTrue(cache.receive(carrier, message));
        assertEquals("vip", cache.apply(carrier).id());
        assertEquals(vip.tag().display(), cache.apply(carrier).tag().display());
        assertTrue(cache.receive(carrier, NetworkTags.encode(carrier, null)));
        assertNull(cache.apply(carrier));
        assertTrue(cache.receive(carrier, message));
        cache.remove(carrier);
        assertNull(cache.apply(carrier));
    }
}
