package top.vulpine.catalog.command.service;

import top.vulpine.catalog.Catalog;
import top.vulpine.catalog.CatalogAction;
import top.vulpine.catalog.Errors;
import top.vulpine.catalog.command.Commands;
import top.vulpine.catalog.command.screen.JoinNotice;
import top.vulpine.catalog.command.screen.Notice;
import top.vulpine.catalog.command.screen.widget.Widgets;
import top.vulpine.catalog.network.Network;
import top.vulpine.catalog.network.Presence;
import top.vulpine.catalog.network.model.Peer;
import top.vulpine.catalog.platform.Viewer;
import top.vulpine.catalog.server.ServerState;
import top.vulpine.catalog.tracking.EnableCheck;
import top.vulpine.catalog.tracking.model.TrackedPlugin;
import top.vulpine.catalog.update.model.UpdateCandidate;
import top.vulpine.commons.log.Logger;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.stream.Collectors;

import static top.vulpine.catalog.command.service.Chat.send;

/**
 * Builds the join notice for a viewer.
 *
 * <p>Open updates and failures are repeated on every join. Applied updates are told once per viewer.
 * On a network the first server a player enters tells about all of them. The next ones only tell what
 * is new.</p>
 */
public final class JoinNews {

    /** How long after a join the notice is sent. */
    private static final Duration DELAY = Duration.ofSeconds(3);

    /** How many times to wait for the first update check before giving up on a join. */
    private static final int ATTEMPTS = 10;

    /** How long after leaving a server a join counts as a switch. */
    private static final Duration SWITCH = Duration.ofSeconds(15);

    /** How long the network remembers what a player was told. */
    private static final Duration MEMORY = Duration.ofDays(30);

    private final Catalog catalog;

    /**
     * What each viewer has heard this session while the network is off.
     */
    private final Map<String, Set<String>> heard = new ConcurrentHashMap<>();

    /**
     * The players on this server that are up to date.
     */
    private final Set<String> told = ConcurrentHashMap.newKeySet();

    /**
     * Something the notice states about one plugin on one server.
     *
     * @param open whether it is repeated on every login
     * @param news what it is remembered under once told, or null when a switch never tells it
     */
    private record Fact(Notice.Kind kind, String projectId, String name, Notice.Place place, boolean open,
                        String news) {
    }

    public JoinNews(Catalog catalog) {
        this.catalog = catalog;
    }

    /**
     * Sends the join notice shortly after a viewer joins. Waits for the first update check.
     *
     * @param online whether the viewer is still connected
     */
    public void greet(Viewer viewer, BooleanSupplier online) {

        // Who logs in to the proxy did not switch servers.
        if (isProxy()) {
            onNetwork(network -> network.forgetLeft(viewer.name()));
        }

        if (!catalog.getConfiguration().get().updates.notifyOnJoin || !viewer.has("notify")) {
            return;
        }

        catalog.getPlatform().later(() -> {
            if (online.getAsBoolean()) {
                greet(viewer, online, switched(viewer), ATTEMPTS);
            }
        }, DELAY);
    }

    private void greet(Viewer viewer, BooleanSupplier online, boolean switched, int attempts) {

        if (!online.getAsBoolean()) {
            return;
        }

        // No answer before the first check. An empty server never runs one.
        if (catalog.getLocal().checkedAt() == null && !catalog.getLocal().plugins().isEmpty()) {

            if (attempts > 1) {
                catalog.getPlatform().later(() -> greet(viewer, online, switched, attempts - 1), DELAY);
                return;
            }

            if (network() == null) {
                return;
            }
        }

        tell(viewer, switched);
    }

    /**
     * Called when a player leaves this server.
     *
     * @return done once the network knows
     */
    public CompletionStage<Void> left(String player) {
        // Nobody who left before the notice counts as told.
        return told.remove(player) ? onNetwork(network -> network.left(player, SWITCH))
                : CompletableFuture.completedFuture(null);
    }

    /**
     * Counts everybody on this server as leaving.
     *
     * <p>Blocks. Called once on shutdown.</p>
     */
    public void stop() {
        List.copyOf(told).stream().map(this::left).toList()
                .forEach(done -> done.toCompletableFuture().join());
    }

    private void tell(Viewer viewer, boolean switched) {

        List<Peer> servers = servers(viewer);

        if (servers.isEmpty()) {
            return;
        }

        List<Fact> facts = servers.stream().flatMap(peer -> facts(peer).stream()).toList();
        Set<String> fresh = remember(viewer.name(), facts.stream().map(Fact::news).filter(Objects::nonNull)
                .collect(Collectors.toSet()));

        List<Fact> shown = facts.stream()
                .filter(fact -> fact.open() && !switched
                        || fact.news() != null && fresh.contains(fact.news())).toList();

        told.add(viewer.name());

        if (shown.isEmpty()) {
            return;
        }

        boolean updatable = shown.stream().anyMatch(fact -> fact.kind() == Notice.Kind.AVAILABLE
                && allowed(viewer, "/catalog update all", fact.place().server()));

        send(viewer, JoinNotice.notice(notices(shown), updatable, servers.size() > 1, isProxy()),
                command -> Commands.PERMISSIONS.allowsSomewhere(viewer, command, catalog));
    }

    /**
     * The servers the notice is about with this one first.
     *
     * @return the servers, or none when another server tells about this one
     */
    private List<Peer> servers(Viewer viewer) {

        Peer here = new Peer(network() == null ? null : catalog.getServerName(), true, null, catalog.getLocal());

        List<Peer> others = here.name() == null ? List.of() : others();

        // The buttons run on the server a player is on.
        if (isProxy()) {
            return others.stream().allMatch(peer -> peer.state().target().platform().isProxy())
                    ? List.of(here) : List.of();
        }

        List<Peer> servers = new ArrayList<>(List.of(here));
        others.stream().filter(peer -> allowed(viewer, "/catalog list", peer.name())).forEach(servers::add);
        return servers;
    }

    /**
     * The other servers that are online, or none when the network cannot be read.
     */
    private List<Peer> others() {

        try {
            return catalog.peers().stream()
                    .filter(peer -> peer.online() && peer.state() != null
                            && !peer.name().equals(catalog.getServerName()))
                    .toList();
        } catch (RuntimeException e) {
            Logger.debug(CatalogAction.NETWORK, "Could not read the servers: " + Errors.rootMessage(e));
            return List.of();
        }
    }

    private boolean allowed(Viewer viewer, String command, String server) {
        return Commands.PERMISSIONS.allows(viewer, Widgets.on(command, elsewhere(server)));
    }

    /**
     * @param server a server's name, or null while the network is off
     * @return the name, or null when it is this server's
     */
    private String elsewhere(String server) {
        return server == null ? null : catalog.elsewhere(server);
    }

    /**
     * Everything there is to tell about a server.
     */
    private List<Fact> facts(Peer peer) {

        ServerState server = peer.state();
        String name = peer.name();
        // A restart makes everything news again.
        String start = name + ":" + server.startedAt() + ":";

        List<Fact> out = new ArrayList<>();
        Set<String> failed = new HashSet<>();
        Map<String, TrackedPlugin> current = server.plugins().stream()
                .collect(Collectors.toMap(TrackedPlugin::projectId, Function.identity()));

        for (EnableCheck.Failure failure : server.failures()) {

            TrackedPlugin tracked = failure.plugin();
            failed.add(tracked.projectId());

            // A removed plugin or one with a build waiting is already dealt with.
            TrackedPlugin now = current.get(tracked.projectId());
            boolean open = now != null && !now.awaitingRestart();

            boolean back = failure.canRollBack();
            String builds = back ? tracked.previousVersionNumber() + " → " + tracked.versionNumber()
                    : tracked.versionNumber();
            Notice.Rollback rollback = back ? new Notice.Rollback(
                    Widgets.on(JoinNotice.rollbackCommand(tracked), elsewhere(name)),
                    tracked.previousVersionNumber(), failure.previousRemoved()) : null;

            out.add(fact(Notice.Kind.DID_NOT_ENABLE, tracked,
                    new Notice.Place(name, builds, failure.reason(), rollback),
                    open,
                    start + "not-enabled:" + tracked.projectId() + ":" + tracked.versionId()));
        }

        Set<String> missed = new HashSet<>();

        for (TrackedPlugin tracked : server.notApplied()) {
            if (tracked.pendingRestart() && current.containsKey(tracked.projectId())) {
                missed.add(tracked.projectId());
                out.add(fact(Notice.Kind.DID_NOT_APPLY, tracked,
                        new Notice.Place(name, tracked.versionNumber() + " is still installed", null, null), true,
                        start + "missed:" + tracked.projectId() + ":" + tracked.stagedVersionId()));
            }
        }

        for (TrackedPlugin tracked : server.applied()) {
            if (!failed.contains(tracked.projectId())) {
                out.add(fact(Notice.Kind.APPLIED, tracked,
                        new Notice.Place(name, tracked.versionNumber(), null, null), false,
                        start + "applied:" + tracked.projectId() + ":" + tracked.versionId()));
            }
        }

        for (TrackedPlugin tracked : server.plugins()) {
            if (tracked.awaitingRestart() && !missed.contains(tracked.projectId())) {
                out.add(fact(Notice.Kind.WAITING, tracked, new Notice.Place(name, null, null, null), true, null));
            }
        }

        for (UpdateCandidate candidate : server.updates().values()) {

            String reason = server.autoUpdateFailures().get(candidate.plugin().projectId());

            out.add(fact(reason == null ? Notice.Kind.AVAILABLE : Notice.Kind.AUTO_UPDATE_FAILED,
                    candidate.plugin(),
                    new Notice.Place(name, candidate.from() + " → " + candidate.to(), reason, null), true, null));
        }

        return out;
    }

    private static Fact fact(Notice.Kind kind, TrackedPlugin plugin, Notice.Place place, boolean open,
                             String news) {
        return new Fact(kind, plugin.projectId(), plugin.displayName(), place, open, news);
    }

    /**
     * One notice per kind of fact with every plugin named once.
     */
    private static List<Notice> notices(List<Fact> facts) {

        List<Notice> out = new ArrayList<>();

        for (Notice.Kind kind : Notice.Kind.values()) {

            Map<String, Notice.Plugin> plugins = new LinkedHashMap<>();

            for (Fact fact : facts) {
                if (fact.kind() == kind) {
                    plugins.computeIfAbsent(fact.projectId(),
                            id -> new Notice.Plugin(fact.name(), new ArrayList<>())).places().add(fact.place());
                }
            }

            if (!plugins.isEmpty()) {
                out.add(new Notice(kind, plugins.values().stream()
                        .sorted(Comparator.comparing(plugin -> plugin.name().toLowerCase(Locale.ROOT)))
                        .toList()));
            }
        }

        return out;
    }

    /**
     * Remembers what a player is told on the network, or on this server while the network is off.
     *
     * @return the news the player had not been told
     */
    private Set<String> remember(String player, Set<String> news) {

        Set<String> fresh = news.isEmpty() ? Set.of()
                : onNetwork(network -> network.tell(player, news, MEMORY)).toCompletableFuture().join();

        if (fresh != null) {
            return fresh;
        }

        Set<String> before = heard.computeIfAbsent(player, name -> ConcurrentHashMap.newKeySet());
        return news.stream().filter(before::add).collect(Collectors.toSet());
    }

    /**
     * Whether a player comes from a server that has already told them.
     */
    private boolean switched(Viewer viewer) {
        return Boolean.TRUE.equals(onNetwork(network -> network.hasLeft(viewer.name()))
                .toCompletableFuture().join());
    }

    private boolean isProxy() {
        return catalog.getLocal().target().platform().isProxy();
    }

    /**
     * @return the answer, or null while the network is off or cannot be reached
     */
    private <T> CompletionStage<T> onNetwork(Function<Network, CompletionStage<T>> call) {

        Network network = network();

        if (network == null) {
            return CompletableFuture.completedFuture(null);
        }

        return call.apply(network).exceptionally(error -> {
            Logger.debug(CatalogAction.NETWORK, "Could not reach Redis: " + Errors.rootMessage(error));
            return null;
        });
    }

    /**
     * @return the network, or null while this server is not on it
     */
    private Network network() {
        Presence presence = catalog.getPresence();
        return presence != null && presence.held() ? catalog.getNetwork() : null;
    }

}
