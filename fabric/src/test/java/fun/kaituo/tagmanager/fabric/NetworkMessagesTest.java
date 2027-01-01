package fun.kaituo.tagmanager.fabric;

import fun.kaituo.tagmanager.CurrentTag;
import fun.kaituo.tagmanager.NetworkTags;
import fun.kaituo.tagmanager.Tag;
import fun.kaituo.tagmanager.TagPlaceholder;
import fun.kaituo.tagmanager.TagDialogRequest;
import fun.kaituo.tagmanager.TagDialogRequestCodec;
import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class NetworkMessagesTest {
    private static final UUID PLAYER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @ParameterizedTest
    @EnumSource(TagDialogRequest.Type.class)
    void decodesRawProxyJsonWithoutALengthPrefix(TagDialogRequest.Type type) {
        Tag tag = new Tag("<gold>称号</gold>", "A description longer than the JSON's opening byte value: " + "x".repeat(200));
        TagDialogRequest request = new TagDialogRequest(type, PLAYER_ID, Map.of("vip", tag));
        byte[] proxyMessage = TagDialogRequestCodec.encode(request);
        RegistryFriendlyByteBuf buffer = buffer(proxyMessage);
        try {
            NetworkMessages.DialogPayload payload = NetworkMessages.DialogPayload.STREAM_CODEC.decode(buffer);

            assertArrayEquals(proxyMessage, payload.bytes());
            assertEquals(TagDialogRequestCodec.CHANNEL, payload.type().id().toString());
            assertFalse(buffer.isReadable(), "The codec must consume the entire plugin message");
            TagDialogRequest decoded = TagDialogRequestCodec.decode(payload.bytes());
            assertEquals(type, decoded.type());
            assertEquals(PLAYER_ID, decoded.playerId());
            assertEquals(tag.prefix, decoded.tags().get("vip").prefix);
            assertEquals(tag.description, decoded.tags().get("vip").description);
        } finally {
            buffer.release();
        }
    }

    @Test
    void decodesSelectorForAPlayerWithNoTags() {
        TagDialogRequest request = new TagDialogRequest(TagDialogRequest.Type.TAG_SELECTOR, PLAYER_ID, Map.of());
        RegistryFriendlyByteBuf buffer = buffer(TagDialogRequestCodec.encode(request));
        try {
            NetworkMessages.DialogPayload payload = NetworkMessages.DialogPayload.STREAM_CODEC.decode(buffer);

            assertEquals(request, TagDialogRequestCodec.decode(payload.bytes()));
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

    @Test
    void encodesTheSameRawJsonAsTheProxy() {
        TagDialogRequest request = new TagDialogRequest(TagDialogRequest.Type.ALL_TAGS, PLAYER_ID,
                Map.of("vip", new Tag("<gold>VIP</gold>", null)));
        byte[] proxyMessage = TagDialogRequestCodec.encode(request);
        RegistryFriendlyByteBuf buffer = buffer(new byte[0]);
        try {
            NetworkMessages.DialogPayload.STREAM_CODEC.encode(buffer, new NetworkMessages.DialogPayload(proxyMessage));

            byte[] encoded = new byte[buffer.readableBytes()];
            buffer.readBytes(encoded);
            assertArrayEquals(proxyMessage, encoded);
        } finally {
            buffer.release();
        }
    }

    @Test
    void rendersProxySnapshotAndClearsItOnBackendSwitch() {
        CurrentTag selected = new CurrentTag("vip", new Tag("<gold>VIP</gold>", "<#12abcd>Info</#12abcd>"));
        RegistryFriendlyByteBuf buffer = buffer(NetworkTags.encode(PLAYER_ID, selected));
        try {
            NetworkTags current = new NetworkTags();
            var payload = NetworkMessages.CurrentPayload.STREAM_CODEC.decode(buffer);
            assertEquals(NetworkTags.CHANNEL, payload.type().id().toString());
            assertTrue(current.receive(PLAYER_ID, payload.bytes()));
            assertEquals("&6VIP", TagPlaceholder.LEGACY_PREFIX.text(current.apply(PLAYER_ID), false));
            assertEquals("&{#12ABCD}Info", TagPlaceholder.LEGACY_DESCRIPTION.text(current.apply(PLAYER_ID), true));
            assertNotNull(TagPlaceholder.MINIMESSAGE.component(current.apply(PLAYER_ID), false).hoverEvent());
            current.remove(PLAYER_ID);
            assertNull(current.apply(PLAYER_ID));
        } finally {
            buffer.release();
        }
    }

    private static RegistryFriendlyByteBuf buffer(byte[] bytes) {
        return new RegistryFriendlyByteBuf(Unpooled.buffer().writeBytes(bytes), RegistryAccess.EMPTY);
    }
}
