package top.vulpine.catalog.paper;

import com.destroystokyo.paper.event.brigadier.AsyncPlayerSendCommandsEvent;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.tree.CommandNode;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import top.vulpine.catalog.Catalog;
import top.vulpine.catalog.command.Commands;
import top.vulpine.catalog.command.screen.widget.Widgets;
import top.vulpine.catalog.platform.Viewer;

import java.util.List;
import java.util.function.BiPredicate;

/**
 * Sends players the servers after {@code /catalog on} as fixed words. The client then marks any other
 * name as wrong.
 */
public final class ServerLiterals implements Listener {

    private static final String NAMESPACE = "catalog:";

    private final Catalog catalog;

    public ServerLiterals(Catalog catalog) {
        this.catalog = catalog;
    }

    @EventHandler
    public void onSend(AsyncPlayerSendCommandsEvent<?> event) {

        Viewer viewer = new PaperViewer(event.getPlayer());

        name(event.getCommandNode(), catalog.knownServers(), (server, command) -> Commands.PERMISSIONS
                .allowsSomewhere(viewer, Widgets.on("/catalog " + command, catalog.elsewhere(server)), catalog));
    }

    /**
     * Replaces the {@code <server>} argument with a word for each server. Without servers it stays.
     *
     * @param allowed whether the player may run a command on a server
     */
    static <S> void name(CommandNode<S> commands, List<String> servers, BiPredicate<String, String> allowed) {

        if (servers.isEmpty()) {
            return;
        }

        CommandNode<S> named = null;

        for (String command : Commands.ROOTS) {
            for (String name : List.of(command, NAMESPACE + command)) {

                CommandNode<S> root = commands.getChild(name);
                CommandNode<S> on = root == null ? null : root.getChild("on");

                if (on == null || on.getChild("server") == null) {
                    continue;
                }

                // Every name of the command takes the same words.
                if (named == null) {
                    named = LiteralArgumentBuilder.<S>literal("on").requires(on.getRequirement()).build();
                    new ServerWords<>(servers, on.getChild("server"), on.getChild(Catalog.EVERY_SERVER), allowed)
                            .addTo(named);
                }

                root.getChildren().remove(on);
                root.addChild(named);
            }
        }
    }

}
