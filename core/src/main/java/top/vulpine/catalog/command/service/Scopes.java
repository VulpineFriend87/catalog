package top.vulpine.catalog.command.service;

import top.vulpine.catalog.Catalog;
import top.vulpine.catalog.Errors;
import top.vulpine.catalog.command.argument.Caller;
import top.vulpine.catalog.command.screen.Outcomes;
import top.vulpine.catalog.modrinth.Projects;
import top.vulpine.catalog.network.model.Peer;
import top.vulpine.catalog.platform.Viewer;
import top.vulpine.catalog.server.ServerState;

import java.time.Instant;
import java.util.List;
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
        this.here = scope(null, null, catalog.getLocal(), catalog.getProjects());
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

            Scope scope = caller.server() == null ? here : open(caller.viewer(), caller.server());

            if (scope != null) {
                work.accept(scope);
            }
        });
    }

    /**
     * A server on the network as it last published itself. Tells the viewer when it cannot be opened.
     *
     * <p>Blocks, so it must be called off the main thread.</p>
     *
     * @return the server, or null when it cannot be opened
     */
    private Scope open(Viewer viewer, String name) {

        if (name.equals(catalog.getServerName())) {
            return here;
        }

        List<Peer> peers;

        try {
            peers = catalog.peers();
        } catch (RuntimeException e) {
            send(viewer, Outcomes.networkUnreachable(Errors.rootMessage(e)));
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

        ServerState state = peer.state();

        return scope(name, peer.online() ? null : peer.inventory().publishedAt(), state,
                new Projects(catalog.getModrinth(), state::target, state::plugin));
    }

    /**
     * @param lastSeen when an offline server last published itself, or null while it is online
     */
    private Scope scope(String server, Instant lastSeen, ServerState state, Projects projects) {

        Lookup lookup = new Lookup(state, projects, catalog.getModrinth());

        return new Scope(server, state, projects, lookup,
                new Screens(catalog, server, lastSeen, state, projects, chat, confirmations, lookup));
    }

}
