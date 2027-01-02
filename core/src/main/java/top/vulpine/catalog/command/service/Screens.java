package top.vulpine.catalog.command.service;

import net.kyori.adventure.text.Component;
import top.vulpine.catalog.Catalog;
import top.vulpine.catalog.Errors;
import top.vulpine.catalog.command.Commands;
import top.vulpine.catalog.command.argument.ListFilter;
import top.vulpine.catalog.command.navigation.Press;
import top.vulpine.catalog.command.navigation.Screen;
import top.vulpine.catalog.command.navigation.Trail;
import top.vulpine.catalog.command.screen.Change;
import top.vulpine.catalog.command.screen.ChangePage;
import top.vulpine.catalog.command.screen.InfoPage;
import top.vulpine.catalog.command.screen.ListPage;
import top.vulpine.catalog.command.screen.NetworkPage;
import top.vulpine.catalog.command.screen.Outcomes;
import top.vulpine.catalog.command.screen.SearchPage;
import top.vulpine.catalog.command.screen.ServersPage;
import top.vulpine.catalog.command.screen.SettingsPage;
import top.vulpine.catalog.command.screen.TrashPage;
import top.vulpine.catalog.command.screen.widget.Widgets;
import top.vulpine.catalog.install.DependencyResolver;
import top.vulpine.catalog.jar.model.InstalledJar;
import top.vulpine.catalog.modrinth.Projects;
import top.vulpine.catalog.modrinth.model.DependencyType;
import top.vulpine.catalog.modrinth.model.ModrinthProject;
import top.vulpine.catalog.modrinth.model.ModrinthVersion;
import top.vulpine.catalog.modrinth.model.ReleaseChannel;
import top.vulpine.catalog.modrinth.model.SearchResults;
import top.vulpine.catalog.network.model.Peer;
import top.vulpine.catalog.platform.Viewer;
import top.vulpine.catalog.server.Server;
import top.vulpine.catalog.tracking.model.TrackedPlugin;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static top.vulpine.catalog.command.service.Chat.send;

/**
 * Sends the screens commands open on one server.
 */
public final class Screens {

    private final Catalog catalog;

    /** The name of the server the screens are about, or null for this one. */
    private final String name;

    /** When the server last published itself, or null while it is online. */
    private final Instant lastSeen;

    private final Server server;

    private final Projects projects;

    private final Confirmations confirmations;

    private final Lookup lookup;

    /**
     * @param name     the server's name, or null for this one
     * @param lastSeen when an offline server last published itself, or null while it is online
     */
    public Screens(Catalog catalog, String name, Instant lastSeen, Server server, Projects projects,
                   Confirmations confirmations, Lookup lookup) {
        this.catalog = catalog;
        this.name = name;
        this.lastSeen = lastSeen;
        this.server = server;
        this.projects = projects;
        this.confirmations = confirmations;
        this.lookup = lookup;
    }

    /**
     * Sends a screen about this server. An offline one gets a line under the title and no actions.
     *
     * @param lines the screen with its title first
     */
    public void show(Viewer viewer, List<Component> lines) {

        if (lastSeen != null) {
            lines.add(1, Widgets.offline(lastSeen));
        }

        send(viewer, lines, command -> lastSeen == null || !Commands.PERMISSIONS.acts(command));
    }

    /**
     * Sends the question asked before an install, update or switch.
     *
     * @param installed the plugin as tracked now, or null for a first install
     * @param here      this screen
     * @param command   what confirming runs
     */
    public void showChange(Viewer viewer, Change change, ModrinthProject project,
                            TrackedPlugin installed, ModrinthVersion version, String notFor,
                            DependencyResolver.Resolution resolution, String data, String here,
                            String command) {

        List<DependencyResolver.Requirement> needs = new ArrayList<>(resolution.missing());
        needs.addAll(resolution.conflicts());

        Press asked = Press.of(data);

        // Its buttons lead to where it was asked from.
        if (asked != null && here.equals(Trail.current(asked.screen()))) {
            String parent = Trail.parent(asked.screen());
            asked = Press.on(parent != null ? parent : new Screen.InfoScreen(project.slug()).token());
        }

        String from = installed == null ? null : installed.versionNumber();
        String replaces = installed != null && installed.pendingRestart()
                ? installed.stagedVersionNumber() : null;

        send(viewer, ChangePage.change(change, project.title(), project.slug(), from, replaces, version,
                notFor, projects.named(needs), asked,
                Trail.within(here, asked == null ? null : asked.screen()), command, name));
    }

    public void showTrash(Viewer viewer, int page) {
        confirmations.abandon(viewer);
        show(viewer, TrashPage.trash(server.trash(), server.trashRetentionDays(), page, name, networked()));
    }

    /**
     * Sends one plugin's settings.
     */
    public void showSettings(Viewer viewer, TrackedPlugin tracked, String from) {
        confirmations.abandon(viewer);
        show(viewer, SettingsPage.settings(tracked, server.defaultSoakMinutes(), from, name));
    }

    /**
     * Sends the plugin list.
     *
     * <p>Blocks, so it must be called off the main thread.</p>
     *
     * @param refresh whether to ask Modrinth again first
     */
    public void showList(Viewer viewer, boolean refresh, Set<ListFilter> filters) {

        confirmations.abandon(viewer);

        if (server.plugins().isEmpty() && server.untracked().isEmpty()) {
            send(viewer, Outcomes.nothingTracked());
            return;
        }

        // An offline server cannot check.
        if (refresh && lastSeen == null) {

            try {
                server.refreshUpdates();
            } catch (Exception ignored) {
                // The list shows the last check.
            }
        }

        show(viewer, ListPage.list(server, filters, name, networked()));
    }

    /**
     * Sends the servers on the network and the connection to it.
     *
     * <p>Blocks, so it must be called off the main thread.</p>
     */
    public void showNetwork(Viewer viewer) {

        confirmations.abandon(viewer);

        if (catalog.getServerName() == null) {
            send(viewer, Outcomes.networkOff());
            return;
        }

        send(viewer, NetworkPage.network(catalog.ping(), peers(), catalog.getServerName(),
                catalog.getPlatform().version()),
                command -> Commands.PERMISSIONS.allowsSomewhere(viewer, command, catalog));
    }

    /**
     * Whether this server is on a network.
     */
    public boolean networked() {
        return catalog.getServerName() != null;
    }

    /**
     * Sends a project's page.
     */
    public void showProject(Viewer viewer, String query) {

        confirmations.abandon(viewer);

        try {

            ModrinthProject project = lookup.projectFor(query);

            if (project == null) {
                send(viewer, Outcomes.unknownPlugin(query));
                return;
            }

            TrackedPlugin tracked = server.plugin(project.id());

            ReleaseChannel channel = tracked != null ? tracked.channel() : server.defaultChannel();

            List<ModrinthVersion> compatible = lookup.compatibleOrEmpty(project.id());
            ModrinthVersion latest = Lookup.newestOn(compatible, channel);
            ModrinthVersion target = Projects.installTarget(compatible);
            InstalledJar untracked = tracked == null ? server.untracked(project.id()) : null;

            // The dependencies of the build the page is about.
            ModrinthVersion described = tracked != null ? lookup.installedBuild(tracked)
                    : untracked != null ? lookup.identified(untracked) : target;

            show(viewer, InfoPage.project(project, lookup.author(project.id()), latest, target, tracked,
                    untracked, server.isSelf(tracked),
                    projects.declared(described, DependencyType.REQUIRED),
                    projects.declared(described, DependencyType.OPTIONAL),
                    server.target().loaders(), catalog.gameVersions(), serversButton(project), name));

        } catch (Exception e) {
            send(viewer, Outcomes.failed(Errors.rootMessage(e)));
        }
    }

    /**
     * Sends where a plugin is installed across the network.
     *
     * <p>Blocks, so it must be called off the main thread.</p>
     */
    public void showServers(Viewer viewer, String query, String from, int page) {

        confirmations.abandon(viewer);

        if (!networked()) {
            send(viewer, Outcomes.networkOff());
            return;
        }

        List<Peer> peers;

        try {
            peers = catalog.peers();
        } catch (RuntimeException e) {
            send(viewer, Outcomes.networkUnreachable(Errors.rootMessage(e)));
            return;
        }

        try {

            ModrinthProject project = lookup.projectFor(query);

            if (project == null) {
                send(viewer, Outcomes.unknownPlugin(query));
                return;
            }

            catalog.refreshUpdates(peers.stream()
                    .filter(peer -> peer.state() != null && peer.state().plugin(project.id()) != null).toList());
            peers = catalog.peers();

            send(viewer, ServersPage.servers(project, peers, catalog.getServerName(), catalog.getLocal(),
                    from, page), ServersPage.offered(peers));

        } catch (Exception e) {
            send(viewer, Outcomes.failed(Errors.rootMessage(e)));
        }
    }

    /**
     * The button to a plugin's servers, or null while there is no other server to show.
     */
    private Component serversButton(ModrinthProject project) {

        List<Peer> peers = peers();
        return peers.size() > 1 ? ServersPage.serversButton(project, peers, catalog.getServerName(),
                new Screen.InfoScreen(project.slug(), name).token()) : null;
    }

    /**
     * The servers on the network, or none when it cannot be read.
     */
    private List<Peer> peers() {

        try {
            return catalog.peers();
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    /**
     * Sends a page of search results.
     *
     * <p>Blocks, so it must be called off the main thread.</p>
     */
    public void showSearch(Viewer viewer, String query, int page) {

        confirmations.abandon(viewer);

        try {

            SearchResults results = projects.search(query, SearchPage.PAGE, (page - 1) * SearchPage.PAGE);

            // Text search does not match project ids. A one-word query that found nothing is tried as one.
            if (results.hits().isEmpty() && !query.contains(" ")) {
                showProject(viewer, query);
                return;
            }

            show(viewer, SearchPage.search(query, results, page, lookup.trackedProjectIds(), name));

        } catch (Exception e) {
            send(viewer, Outcomes.failed(Errors.rootMessage(e)));
        }
    }

}
