package fun.kaituo.tagmanager.paper;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.LiteralCommandNode;
import fun.kaituo.tagmanager.CurrentTag;
import fun.kaituo.tagmanager.NetworkTags;
import fun.kaituo.tagmanager.Tag;
import fun.kaituo.tagmanager.TagDialogRenderer;
import fun.kaituo.tagmanager.TagDialogRequestCodec;
import fun.kaituo.tagmanager.TagsMap;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.HashMap;
import java.util.UUID;
import java.util.function.Function;

/** Shared lifecycle for the native-dialog and legacy-inventory Paper builds. */
public abstract class AbstractTagManagerPlugin extends JavaPlugin {
    private Configuration configuration;
    private TagsMap tags;
    private Runnable unregisterExpansion;

    protected abstract TagDialogRenderer createRenderer();

    protected final boolean networkMode() {
        return configuration.get().network;
    }

    @Override
    public void onEnable() {
        configuration = new Configuration(new File(getDataFolder(), "config.json"), getSLF4JLogger());
        configuration.load();

        TagDialogRenderer dialogs = createRenderer();
        if (configuration.get().network) {
            NetworkMessages messages = new NetworkMessages(dialogs, getSLF4JLogger(), this);
            getServer().getMessenger().registerIncomingPluginChannel(this, TagDialogRequestCodec.CHANNEL, messages);
            NetworkTags current = new NetworkTags();
            getServer().getMessenger().registerIncomingPluginChannel(this, NetworkTags.CHANNEL, (channel, player, bytes) -> {
                if (!current.receive(player.getUniqueId(), bytes)) {
                    getSLF4JLogger().warn("Discarded invalid tag update for {}", player.getUniqueId());
                }
            });
            getServer().getPluginManager().registerEvents(new Listener() {
                @EventHandler public void onQuit(PlayerQuitEvent event) {
                    current.remove(event.getPlayer().getUniqueId());
                }
            }, this);
            registerExpansion(current);
            getSLF4JLogger().info("Network mode enabled; Velocity owns commands and tag data");
            return;
        }

        tags = new TagsMap(new File(getDataFolder(), "tags.json"), new HashMap<String, Tag>(), getSLF4JLogger());
        tags.load();
        registerExpansion(id -> CurrentTag.lookup(id, tags));
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
            new PaperTagCommands(tags, getSLF4JLogger(), dialogs, this).register(dispatcher);
            @SuppressWarnings("unchecked")
            LiteralCommandNode<CommandSourceStack> command =
                    (LiteralCommandNode<CommandSourceStack>) dispatcher.getRoot().getChild("tags");
            event.registrar().register(command);
        });
    }

    private void registerExpansion(Function<UUID, CurrentTag> lookup) {
        if (!getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            getSLF4JLogger().warn("Install PlaceholderAPI to use %tagmanager_minimessage% and other tag placeholders.");
            return;
        }
        TagExpansion expansion = new TagExpansion(getPluginMeta().getVersion(), lookup, configuration.get().legacyBracedHex);
        if (expansion.register()) unregisterExpansion = expansion::unregister;
        else getSLF4JLogger().error("Could not register the tagmanager PlaceholderAPI expansion");
    }

    @Override
    public void onDisable() {
        if (unregisterExpansion != null) unregisterExpansion.run();
        // Shutdown persistence is deliberately synchronous so server exit cannot outrun writes.
        if (tags != null) tags.save();
        getServer().getMessenger().unregisterIncomingPluginChannel(this);
        getServer().getMessenger().unregisterOutgoingPluginChannel(this);
    }
}
