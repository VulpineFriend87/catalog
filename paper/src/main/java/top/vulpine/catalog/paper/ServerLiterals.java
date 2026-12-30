package top.vulpine.catalog.paper;

import com.destroystokyo.paper.event.brigadier.AsyncPlayerSendCommandsEvent;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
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
                .allows(viewer, Widgets.on("/catalog " + command, catalog.elsewhere(server))));
    }

    /**
     * Replaces the {@code <server>} argument with a word for each server. Without servers it stays.
     *
     * @param allowed whether the player may run a command on a server
     */
    static <S> void name(CommandNode<S> root, List<String> servers, BiPredicate<String, String> allowed) {

        if (servers.isEmpty()) {
            return;
        }

        for (String command : Commands.ROOTS) {
            nameIn(root.getChild(command), servers, allowed);
            nameIn(root.getChild(NAMESPACE + command), servers, allowed);
        }
    }

    private static <S> void nameIn(CommandNode<S> command, List<String> servers,
                                   BiPredicate<String, String> allowed) {

        CommandNode<S> on = command == null ? null : command.getChild("on");
        CommandNode<S> argument = on == null ? null : on.getChild("server");

        if (argument == null) {
            return;
        }

        CommandNode<S> named = LiteralArgumentBuilder.<S>literal("on").requires(on.getRequirement()).build();

        for (String server : servers) {

            LiteralCommandNode<S> word = LiteralArgumentBuilder.<S>literal(server)
                    .requires(argument.getRequirement())
                    .executes(allowed.test(server, "list") ? argument.getCommand() : null)
                    .build();

            argument.getChildren().stream()
                    .filter(child -> allowed.test(server, child.getName()))
                    .forEach(word::addChild);

            if (word.getCommand() != null || !word.getChildren().isEmpty()) {
                named.addChild(word);
            }
        }

        command.getChildren().remove(on);
        command.addChild(named);
    }

}
