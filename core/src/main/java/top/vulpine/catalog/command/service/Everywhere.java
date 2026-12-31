package top.vulpine.catalog.command.service;

import net.kyori.adventure.text.Component;
import top.vulpine.catalog.Catalog;
import top.vulpine.catalog.Errors;
import top.vulpine.catalog.command.Commands;
import top.vulpine.catalog.command.argument.Caller;
import top.vulpine.catalog.command.argument.ChosenServers;
import top.vulpine.catalog.command.argument.ListFilter;
import top.vulpine.catalog.command.navigation.Press;
import top.vulpine.catalog.command.navigation.Screen;
import top.vulpine.catalog.command.navigation.Trail;
import top.vulpine.catalog.command.screen.AllPluginsPage;
import top.vulpine.catalog.command.screen.Outcomes;
import top.vulpine.catalog.command.screen.ServersPage;
import top.vulpine.catalog.command.screen.widget.Widgets;
import top.vulpine.catalog.network.NetworkException;
import top.vulpine.catalog.network.model.Peer;
import top.vulpine.catalog.platform.Viewer;
import top.vulpine.catalog.tracking.model.TrackedPlugin;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

import static top.vulpine.catalog.command.service.Chat.send;

/**
 * Commands about several servers on the network.
 *
 * <p>One for every server covers those the viewer may run it on.</p>
 */
public final class Everywhere {

    private final Catalog catalog;

    private final Chat chat;

    private final Confirmations confirmations;

    private final Scopes scopes;

    public Everywhere(Catalog catalog, Chat chat, Confirmations confirmations, Scopes scopes) {
        this.catalog = catalog;
        this.chat = chat;
        this.confirmations = confirmations;
        this.scopes = scopes;
    }

    /**
     * Runs a command's work off the main thread with the servers it covers.
     */
    public void run(Caller caller, Consumer<List<Peer>> work) {

        chat.runAsync(caller.viewer(), Outcomes.stillWaiting("the servers"), () -> {

            List<Peer> peers = peers(caller.viewer(), caller.server(), caller.allowed());

            if (peers != null) {
                work.accept(peers);
            }
        });
    }

    /**
     * Changes one plugin on every server that has it.
     *
     * @param data what the button carried, or null when the command was typed
     * @param work changes it on one server and says what happened
     */
    public void change(Caller caller, String query, String data,
                       BiFunction<Scope, TrackedPlugin, Component> work) {

        run(caller, peers -> {

            // One plugin for all of them. The start of a name can fit a different one on each.
            TrackedPlugin wanted = Lookup.resolve(peers.stream().filter(peer -> peer.state() != null)
                    .flatMap(peer -> peer.state().plugins().stream()).toList(), query);

            if (wanted == null) {
                send(caller.viewer(), Outcomes.unknownPlugin(query));
                return;
            }

            String project = wanted.projectId();

            onEach(caller.viewer(), peers.stream()
                    .filter(peer -> peer.state() == null || peer.state().plugin(project) != null)
                    .toList(), data, scope -> List.of(work.apply(scope, scope.server().plugin(project))));
        });
    }

    /**
     * Downloads every open update on the servers.
     *
     * @param data what the button carried, or null when the command was typed
     */
    public void updateAll(Caller caller, String data) {

        run(caller, peers -> onEach(caller.viewer(), peers, data,
                scope -> scope.installs().stageAll(caller.viewer()).lines()));
    }

    /**
     * Works on several servers at once. Sends a line for each outcome.
     */
    private void onEach(Viewer viewer, List<Peer> peers, String data, Function<Scope, List<Component>> work) {

        List<CompletableFuture<List<Component>>> running = peers.stream()
                .map(peer -> CompletableFuture.supplyAsync(() -> outcomes(peer, work),
                        catalog.getPlatform()::async))
                .toList();

        List<Component> outcomes = running.stream().flatMap(one -> one.join().stream()).toList();

        if (Screen.parse(Trail.current(Press.screenOf(data))) instanceof Screen.ListScreen list) {
            list(viewer, list.server(), true, list.filters());
        }

        send(viewer, outcomes);
    }

    private List<Component> outcomes(Peer peer, Function<Scope, List<Component>> work) {

        if (peer.state() == null) {
            return List.of(Outcomes.unreadableServer(peer.name(), peer.inventory().catalog()));
        }

        if (!peer.online()) {
            return List.of(Outcomes.offlineServer(peer.name()));
        }

        try {
            return work.apply(scopes.scope(peer)).stream()
                    .map(outcome -> Outcomes.onServer(peer.name(), outcome)).toList();
        } catch (NetworkException e) {
            // Names the server that did not answer.
            return List.of(Outcomes.failed(Errors.rootMessage(e)));
        } catch (Exception e) {
            return List.of(Outcomes.onServer(peer.name(), Outcomes.failed(Errors.rootMessage(e))));
        }
    }

    /**
     * Sends the plugins on the servers.
     *
     * @param refresh whether to ask Modrinth again first
     */
    public void showList(Caller caller, boolean refresh, Set<ListFilter> filters) {
        chat.runAsync(caller.viewer(), () -> list(caller.viewer(), caller.server(), refresh, filters));
    }

    private void list(Viewer viewer, String servers, boolean refresh, Set<ListFilter> filters) {

        confirmations.abandon(viewer);
        List<Peer> peers = peers(viewer, servers, allowed(viewer, "/catalog list"));

        if (peers == null) {
            return;
        }

        if (peers.stream().allMatch(peer -> peer.state() == null || peer.state().plugins().isEmpty())) {
            send(viewer, Outcomes.nothingTracked());
            return;
        }

        // Only this server can ask. The others publish their own answer.
        if (refresh && peers.stream().anyMatch(peer -> peer.name().equals(catalog.getServerName()))) {

            try {
                catalog.getLocal().refreshUpdates();
            } catch (Exception ignored) {
                // Shown under the list header.
            }
        }

        String update = "/catalog update";
        Predicate<String> updates = allowed(viewer, update);
        boolean offered = Commands.PERMISSIONS.allowsSomewhere(viewer, Widgets.on(update, servers), catalog);

        show(viewer, AllPluginsPage.list(peers, servers, catalog.getServerName(), filters,
                peer -> offered && peer.online() && updates.test(catalog.elsewhere(peer.name()))));
    }

    /**
     * Sends a screen about several servers.
     */
    public void show(Viewer viewer, List<Component> lines) {
        send(viewer, lines, command -> Commands.PERMISSIONS.allowsSomewhere(viewer, command, catalog));
    }

    /**
     * @return whether the viewer may run the command on a server or on this one for null
     */
    private static Predicate<String> allowed(Viewer viewer, String command) {
        return server -> Commands.PERMISSIONS.allows(viewer, Widgets.on(command, server));
    }

    /**
     * The servers a command covers with this one first. Tells the viewer when there is no network.
     *
     * <p>Blocks, so it must be called off the main thread.</p>
     *
     * @return the servers, or null when there is no network
     */
    private List<Peer> peers(Viewer viewer, String servers, Predicate<String> allowed) {

        String self = catalog.getServerName();

        if (self == null) {
            send(viewer, Outcomes.networkOff());
            return null;
        }

        List<Peer> peers = scopes.peers(viewer);

        // This server is read as it is now.
        return peers == null ? null : ServersPage.ordered(peers, self).stream()
                .filter(peer -> ChosenServers.include(servers, peer.name())
                        && allowed.test(catalog.elsewhere(peer.name())))
                .map(peer -> peer.name().equals(self)
                        ? new Peer(self, true, peer.inventory(), catalog.getLocal()) : peer)
                .toList();
    }

}
