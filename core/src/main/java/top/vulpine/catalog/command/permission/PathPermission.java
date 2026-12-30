package top.vulpine.catalog.command.permission;

import org.jetbrains.annotations.NotNull;
import revxrsal.commands.Lamp;
import revxrsal.commands.command.CommandActor;
import revxrsal.commands.command.CommandPermission;
import revxrsal.commands.command.ExecutableCommand;
import top.vulpine.catalog.Catalog;
import top.vulpine.catalog.command.argument.Caller;
import top.vulpine.catalog.platform.Viewer;

import java.util.List;
import java.util.function.Function;

/**
 * What Lamp asks before it shows or runs one path of a command.
 *
 * <p>A path with {@code <server>} is shown to who may run it on at least one server. The server
 * itself is checked with {@link #allowsOn} once it is read.</p>
 */
public final class PathPermission<A extends CommandActor> implements CommandPermission<A> {

    private final String node;

    private final Function<A, Viewer> viewers;

    private final Lamp<A> lamp;

    /** Whether the path has {@code <server>}. Lamp only tells once the command is registered. */
    private volatile boolean namesServer;

    /**
     * @param node    the node on the command's {@link RequiresPermission}
     * @param viewers the viewer of a platform's command sender
     */
    public PathPermission(String node, Function<A, Viewer> viewers, Lamp<A> lamp) {
        this.node = node;
        this.viewers = viewers;
        this.lamp = lamp;
    }

    /**
     * Reads from a command's path whether it names a server.
     */
    public static void registered(ExecutableCommand<?> command) {
        if (command.permission() instanceof PathPermission<?> permission) {
            permission.namesServer = command.parameters().values().stream()
                    .anyMatch(parameter -> parameter.type() == Caller.class);
        }
    }

    /**
     * @param server the server the command is about, or null for this one
     * @return whether the actor may run the command on that server
     */
    @SuppressWarnings("unchecked")
    public static <A extends CommandActor> boolean allowsOn(ExecutableCommand<A> command, A actor, String server) {
        return ((PathPermission<A>) command.permission()).allowsOn(actor, server);
    }

    private boolean allowsOn(A actor, String server) {
        return CommandPermissions.allowsOn(viewers.apply(actor), server, node);
    }

    @Override
    public boolean isExecutableBy(@NotNull A actor) {

        List<String> servers = namesServer ? catalog().knownServers() : List.of();

        return servers.isEmpty() ? allowsOn(actor, null)
                : servers.stream().anyMatch(server -> allowsOn(actor, catalog().elsewhere(server)));
    }

    private Catalog catalog() {
        return lamp.dependency(Catalog.class);
    }

}
