package top.vulpine.catalog.command.service;

import top.vulpine.catalog.Catalog;
import top.vulpine.catalog.Errors;
import top.vulpine.catalog.command.argument.Caller;
import top.vulpine.catalog.command.screen.Outcomes;
import top.vulpine.catalog.modrinth.Projects;
import top.vulpine.catalog.network.model.Peer;
import top.vulpine.catalog.platform.Viewer;
import top.vulpine.catalog.server.RemoteServer;
import top.vulpine.catalog.server.Server;
import top.vulpine.catalog.server.ServerState;
import top.vulpine.catalog.tracking.model.TrackedPlugin;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static top.vulpine.catalog.command.service.Chat.send;

/**
 * The server each command works on.
 */
public final class Scopes {

    private final Catalog catalog;

    private final Chat chat;

    private final Confirmations confirmations;

    private final Scope here;

    public Scopes(Catalog catalog, Chat chat, Confirmations confirmations) {
        this.catalog = catalog;
        this.chat = chat;
        this.confirmations = confirmations;
        this.here = new Scope(catalog, confirmations, null, null, catalog.getLocal(), catalog.getProjects());
    }

    /**
     * @return this server
     */
    public Scope here() {
        return here;
    }

    /**
     * Runs a command's work off the main thread on the server it is about.
     */
    public void run(Caller caller, Consumer<Scope> work) {

        chat.runAsync(caller.viewer(), () -> {

            Scope scope = open(caller);

            if (scope != null) {
                work.accept(scope);
            }
        });
    }

    /**
     * Runs a command that changes the server it is about. An offline server is refused. Tells the
     * viewer when the work fails.
     */
    public void act(Caller caller, Consumer<Scope> work) {

        Viewer viewer = caller.viewer();
        String server = caller.server();

        chat.runAsync(viewer, Outcomes.stillWaiting(server == null ? "Modrinth" : server), () -> {

            Scope scope = open(caller);

            if (scope == null) {
                return;
            }

            if (scope.lastSeen() != null) {
                send(viewer, Outcomes.offlineServer(server));
                return;
            }

            try {
                work.accept(scope);
            } catch (Exception e) {
                send(viewer, Outcomes.failed(Errors.rootMessage(e)));
            }
        });
    }

    /**
     * Runs {@link #act} on one of the server's managed plugins. Tells the viewer when there is no
     * such plugin.
     */
    public void act(Caller caller, String query, BiConsumer<Scope, TrackedPlugin> work) {

        act(caller, scope -> {

            TrackedPlugin tracked = scope.lookup().resolve(query);

            if (tracked == null) {
                send(caller.viewer(), Outcomes.unknownPlugin(query));
                return;
            }

            work.accept(scope, tracked);
        });
    }

    /**
     * The server a command is about. Tells the viewer when it cannot be opened.
     *
     * <p>Blocks, so it must be called off the main thread.</p>
     *
     * @return the server, or null when it cannot be opened
     */
    private Scope open(Caller caller) {

        Viewer viewer = caller.viewer();
        String name = caller.server();

        if (name == null) {
            return here;
        }

        List<Peer> peers = peers(viewer);

        if (peers == null) {
            return null;
        }

        Peer peer = peers.stream().filter(one -> one.name().equals(name)).findFirst().orElse(null);

        if (peer == null) {
            send(viewer, Outcomes.unknownServer(name));
            return null;
        }

        if (peer.state() == null) {
            send(viewer, Outcomes.unreadableServer(name, peer.inventory().catalog()));
            return null;
        }

        return scope(peer);
    }

    /**
     * The servers on the network. Tells the viewer when it cannot be read.
     *
     * <p>Blocks, so it must be called off the main thread.</p>
     *
     * @return the servers, or null when the network cannot be read
     */
    List<Peer> peers(Viewer viewer) {

        try {
            return catalog.peers();
        } catch (RuntimeException e) {
            send(viewer, Outcomes.networkUnreachable(Errors.rootMessage(e)));
            return null;
        }
    }

    /**
     * @param peer a server this Catalog can read
     */
    Scope scope(Peer peer) {

        String name = catalog.elsewhere(peer.name());

        if (name == null) {
            return here;
        }

        Server server = new RemoteServer(peer.state(), () -> published(peer),
                action -> catalog.ask(name, action));

        return new Scope(catalog, confirmations, name, peer.online() ? null : peer.inventory().publishedAt(),
                server, new Projects(catalog.getModrinth(), server::target, server::plugin));
    }

    /**
     * What a server holds now. What it held before when it cannot be read any more.
     */
    private ServerState published(Peer before) {

        try {
            return catalog.peers().stream()
                    .filter(peer -> peer.name().equals(before.name()) && peer.state() != null)
                    .findFirst().orElse(before).state();
        } catch (RuntimeException e) {
            return before.state();
        }
    }

}
