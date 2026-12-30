package top.vulpine.catalog.paper;

import com.destroystokyo.paper.event.brigadier.AsyncPlayerSendCommandsEvent;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import top.vulpine.catalog.command.Commands;

import java.util.List;
import java.util.function.Supplier;

/**
 * Sends players the servers after {@code /catalog on} as fixed words. The client then marks any other
 * name as wrong.
 */
public final class ServerLiterals implements Listener {

    private static final String NAMESPACE = "catalog:";

    private final Supplier<List<String>> servers;

    /**
     * @param servers the names {@code /catalog on} takes
     */
    public ServerLiterals(Supplier<List<String>> servers) {
        this.servers = servers;
    }

    @EventHandler
    public void onSend(AsyncPlayerSendCommandsEvent<?> event) {
        name(event.getCommandNode(), servers.get());
    }

    /**
     * Replaces the {@code <server>} argument with a word for each server. Without servers it stays.
     */
    static <S> void name(CommandNode<S> root, List<String> servers) {

        if (servers.isEmpty()) {
            return;
        }

        for (String command : Commands.ROOTS) {
            nameIn(root.getChild(command), servers);
            nameIn(root.getChild(NAMESPACE + command), servers);
        }
    }

    private static <S> void nameIn(CommandNode<S> command, List<String> servers) {

        CommandNode<S> on = command == null ? null : command.getChild("on");
        CommandNode<S> argument = on == null ? null : on.getChild("server");

        if (argument == null) {
            return;
        }

        CommandNode<S> named = LiteralArgumentBuilder.<S>literal("on").requires(on.getRequirement()).build();

        for (String server : servers) {

            LiteralCommandNode<S> word = LiteralArgumentBuilder.<S>literal(server)
                    .requires(argument.getRequirement())
                    .executes(argument.getCommand())
                    .build();

            argument.getChildren().forEach(word::addChild);
            named.addChild(word);
        }

        command.getChildren().remove(on);
        command.addChild(named);
    }

}
