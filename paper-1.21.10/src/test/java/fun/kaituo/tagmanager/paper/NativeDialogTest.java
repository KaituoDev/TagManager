package fun.kaituo.tagmanager.paper;

import fun.kaituo.tagmanager.TagDialogRequest;
import org.bukkit.Server;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.Mockito.*;

class NativeDialogTest {
    @Test
    void usesNativeRendererAndIgnoresRequestsAfterDisconnect() {
        TagManagerPlugin plugin = mock(TagManagerPlugin.class);
        Server server = mock(Server.class);
        when(plugin.getServer()).thenReturn(server);
        when(plugin.createRenderer()).thenCallRealMethod();

        var renderer = assertInstanceOf(PaperTagDialogRenderer.class, plugin.createRenderer());
        UUID id = UUID.randomUUID();
        renderer.show(new TagDialogRequest(TagDialogRequest.Type.TAG_SELECTOR, id, Map.of()));
        verify(server).getPlayer(id);
    }
}
