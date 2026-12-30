package top.vulpine.catalog;

import lombok.Getter;
import top.vulpine.catalog.config.Config;
import top.vulpine.catalog.history.History;
import top.vulpine.catalog.install.Downloader;
import top.vulpine.catalog.install.Installer;
import top.vulpine.catalog.json.Json;
import top.vulpine.catalog.modrinth.GameVersions;
import top.vulpine.catalog.modrinth.ModrinthClient;
import top.vulpine.catalog.modrinth.Projects;
import top.vulpine.catalog.modrinth.model.SearchResults;
import top.vulpine.catalog.network.Network;
import top.vulpine.catalog.network.Presence;
import top.vulpine.catalog.network.RedisNetwork;
import top.vulpine.catalog.network.SignedNetwork;
import top.vulpine.catalog.network.model.Inventory;
import top.vulpine.catalog.network.model.Peer;
import top.vulpine.catalog.platform.ExitTasks;
import top.vulpine.catalog.platform.Platform;
import top.vulpine.catalog.server.LocalServer;
import top.vulpine.catalog.server.Server;
import top.vulpine.catalog.tracking.EnableCheck;
import top.vulpine.catalog.tracking.IgnoreList;
import top.vulpine.catalog.tracking.Library;
import top.vulpine.catalog.tracking.Settings;
import top.vulpine.catalog.tracking.TrackingException;
import top.vulpine.catalog.tracking.TrackingStore;
import top.vulpine.catalog.tracking.model.TrackedPlugin;
import top.vulpine.catalog.tracking.model.TrackingDefaults;
import top.vulpine.catalog.trash.Removals;
import top.vulpine.catalog.trash.TrashBin;
import top.vulpine.catalog.update.Updates;
import top.vulpine.catalog.update.model.ServerTarget;
import top.vulpine.commons.log.Logger;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Catalog's services for one platform.
 */
@Getter
public final class Catalog {

    /** How long changes are gathered before the inventory goes out. */
    private static final Duration SETTLE = Duration.ofSeconds(1);

    /** The shortest secret the network accepts. */
    private static final int SECRET_LENGTH = 16;

    /** What a server name on the network may hold. */
    private static final Pattern SERVER_NAME = Pattern.compile("[a-z0-9_-]{1,32}");

    private final Platform platform;

    private final Supplier<Config> configuration;

    /** When this server came up. */
    private final Instant startedAt = Instant.now();

    private ModrinthClient modrinth;
    private TrackingStore tracking;
    private IgnoreList ignored;
    private Downloader downloader;
    private TrashBin trash;
    private History history;
    private Settings settings;
    private Projects projects;
    private ExitTasks exitTasks;
    private Removals removals;
    private Installer installer;
    private Updates updates;
    private Library library;
    private EnableCheck enableCheck;

    /** This server as commands see it. */
    private Server local;

    /** Null while the network is off. */
    private volatile Network network;
    private volatile Presence presence;

    /** Whether a publish is already on its way. */
    private final AtomicBoolean publishing = new AtomicBoolean();

    /** This server's name on the network, or null while the network is off. */
    private volatile String serverName;

    /** The names on the network as of the last publish. Read by tab completion. */
    private volatile List<String> knownServers = List.of();

    /** The slugs installed anywhere on the network as of the last publish. Read by tab completion. */
    private volatile List<String> knownPlugins = List.of();

    /** Every Minecraft version Modrinth knows. Loaded on first use. */
    private volatile GameVersions gameVersions;

    /**
     * @param configuration the current configuration
     */
    public Catalog(Platform platform, Supplier<Config> configuration) {
        this.platform = platform;
        this.configuration = configuration;
    }

    /**
     * Loads the state, wires the services and starts the first scan.
     *
     * @return false when the state files could not be read
     */
    public boolean start() {

        banner();
        generateSecret();

        Path data = platform.dataFolder();

        this.modrinth = ModrinthClient.builder()
                .userAgent("VulpineFriend87/Catalog/" + platform.version() + " (vulpine.top)")
                .token(configuration.get().modrinth.token)
                .cacheDirectory(data.resolve("cache"))
                .build();

        if (!loadState(data.resolve("data"))) {
            return false;
        }

        this.downloader = new Downloader(modrinth, data.resolve("staging"));
        this.trash = new TrashBin(data.resolve("trash"));
        this.history = new History(data.resolve("data").resolve("history.json"));
        this.history.load();

        this.settings = new Settings(tracking, this::defaults, history);
        this.projects = new Projects(modrinth, platform::target, tracking::byProjectId);
        this.exitTasks = new ExitTasks(data, platform.ownJar());
        this.exitTasks.report();

        this.removals = new Removals(platform, trash, tracking, this::defaults, startedAt, history,
                exitTasks);
        this.installer = new Installer(platform, downloader, tracking, removals, this::defaults, history);
        this.updates = new Updates(platform, modrinth, tracking, installer,
                () -> configuration.get().tracking.defaults.soakMinutes, projects::missingFor,
                projects::named, history, () -> library.index());
        this.library = new Library(platform, modrinth, tracking, ignored, this::defaults,
                () -> configuration.get().tracking.autoTrack, history);
        this.enableCheck = new EnableCheck(platform, library, history, modrinth);
        this.local = new LocalServer(platform, configuration, tracking, library, updates, enableCheck,
                installer, removals, settings, history, this::changed);

        Runtime.getRuntime().addShutdownHook(new Thread(this::exit, "Catalog exit tasks"));

        platform.async(this::index);
        platform.async(this::pruneTrash);
        scheduleUpdateChecks();

        if (configuration.get().network.enabled) {
            platform.async(this::joinNetwork);
        }

        return true;
    }

    public void stop() {

        if (presence != null) {
            presence.leave();
        }

        if (network != null) {
            network.close();
        }

        if (modrinth != null) {
            modrinth.close();
        }
    }

    /**
     * Connects to Redis and takes this server's name.
     */
    private void joinNetwork() {

        Config.Network settings = configuration.get().network;
        String name = settings.serverName.trim();

        if (!SERVER_NAME.matcher(name).matches()) {
            Logger.error(CatalogAction.NETWORK, "network.server_name must be up to 32 lowercase letters,"
                    + " digits, - and _. The network is off.");
            return;
        }

        if (settings.secret.length() < SECRET_LENGTH) {
            Logger.error(CatalogAction.NETWORK, "network.secret must be at least " + SECRET_LENGTH
                    + " characters and the same on every server. The network is off.");
            return;
        }

        try {
            network = new SignedNetwork(RedisNetwork.connect(settings.redis.address(),
                    Duration.ofDays(Math.max(settings.offlineDays, 0))), settings.secret);
        } catch (RuntimeException e) {
            Logger.error(CatalogAction.NETWORK, "Could not connect to Redis: " + Errors.rootMessage(e)
                    + ". The network is off.");
            return;
        }

        serverName = name;
        presence = new Presence(network, name, platform::later, platform::repeat, () -> publish(name));
        presence.join();
    }

    /**
     * Keeps the names tab completion offers.
     *
     * @param inventories every published inventory as JSON by server name
     */
    private void remember(Map<String, String> inventories) {

        Set<String> plugins = new TreeSet<>();

        for (String json : inventories.values()) {
            for (Inventory.Plugin plugin : Json.gson().fromJson(json, Inventory.class).plugins()) {
                if (plugin.slug() != null) {
                    plugins.add(plugin.slug());
                }
            }
        }

        knownServers = inventories.keySet().stream().sorted().toList();
        knownPlugins = List.copyOf(plugins);
    }

    /**
     * Every server on the network, this one included. Sorted by name.
     *
     * <p>Blocks, so it must be called off the main thread.</p>
     *
     * @return the servers, or an empty list while the network is off
     */
    public List<Peer> peers() {

        Network current = network;

        if (current == null) {
            return List.of();
        }

        Map<String, String> inventories = current.inventories().toCompletableFuture().join();
        Set<String> online = current.online().toCompletableFuture().join();
        List<Peer> peers = new ArrayList<>();

        for (Map.Entry<String, String> entry : inventories.entrySet()) {
            peers.add(new Peer(entry.getKey(), online.contains(entry.getKey()),
                    Json.gson().fromJson(entry.getValue(), Inventory.class)));
        }

        peers.sort(Comparator.comparing(Peer::name));
        knownServers = peers.stream().map(Peer::name).toList();

        return peers;
    }

    /**
     * Blocks, so it must be called off the main thread.
     *
     * @return how long the network took to answer, or null when it did not
     */
    public Duration ping() {

        Network current = network;

        if (current == null) {
            return null;
        }

        try {
            return current.ping().toCompletableFuture().join();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * Sends this server's inventory to the network.
     */
    private void publish(String name) {

        ServerTarget target = platform.target();

        Inventory inventory = Inventory.builder()
                .server(name)
                .platform(target.platform().id())
                .serverVersion(platform.serverVersion())
                .catalog(platform.version())
                .publishedAt(Instant.now())
                .plugins(Inventory.plugins(local.plugins(), local.updates()))
                .untracked(local.untracked().size())
                .history(local.history())
                .trash(local.trash())
                .build();

        network.publish(name, Json.compact().toJson(inventory)).whenComplete((done, error) -> {
            if (error != null) {
                Logger.warn(CatalogAction.NETWORK, "Could not publish " + name + ": "
                        + Errors.rootMessage(error));
            }
        });

        network.inventories().thenAccept(this::remember);
    }

    /**
     * Writes a random network secret into the config when it has none.
     */
    private void generateSecret() {

        Config config = configuration.get();

        if (!config.network.secret.isEmpty()) {
            return;
        }

        byte[] bytes = new byte[24];
        new SecureRandom().nextBytes(bytes);
        config.network.secret = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        config.save();
    }

    private void banner() {

        String[] banner = {
                "",
                "<light_purple>    ┏┓     ┓",
                "<light_purple>    ┃ ┏┓╋┏┓┃┏┓┏┓",
                "<light_purple>    ┗┛┗┻┗┗┻┗┗┛┗┫",
                "<light_purple>               ┛",
                "",
                "<white>    By <light_purple>" + String.join(", ", platform.authors()),
                "<white>    Version: <light_purple>" + platform.version(),
                ""
        };

        for (String line : banner) {
            Logger.system(line);
        }
    }

    /**
     * Queues the builds waiting at {@link Platform#stagedAtExit} over their jars and runs the exit
     * tasks.
     */
    private void exit() {

        Path folder = platform.pluginsFolder();

        for (TrackedPlugin plugin : tracking.pendingRestart()) {

            Path staged = plugin.stagedAs() == null ? null : platform.stagedAtExit(plugin.stagedAs());

            if (staged != null && Files.exists(staged)) {
                exitTasks.replace(staged, folder.resolve(plugin.fileName()),
                        folder.resolve(plugin.stagedAs()));
            }
        }

        exitTasks.run();
    }

    private boolean loadState(Path data) {

        tracking = new TrackingStore(data.resolve("tracked.json"));
        ignored = new IgnoreList(data.resolve("ignored.json"));

        try {
            tracking.load();
            ignored.load();
        } catch (TrackingException e) {
            Logger.error(CatalogAction.CONFIG, e.getMessage());
            return false;
        }

        Logger.debug(CatalogAction.SETUP, "Loaded " + tracking.size() + " tracked plugins, "
                + ignored.size() + " ignore entries.");

        return true;
    }

    private void index() {

        downloader.clean();

        boolean indexed = library.index();
        enableCheck.scanned();

        if (indexed) {
            updates.check();
        }

        changed();
    }

    private void scheduleUpdateChecks() {

        int minutes = configuration.get().updates.checkIntervalMinutes;

        if (minutes <= 0) {
            Logger.debug(CatalogAction.SETUP, "Periodic update checks are off.");
            return;
        }

        platform.repeat(() -> {
            updates.check();
            changed();
        }, Duration.ofMinutes(minutes));
        Logger.debug(CatalogAction.SETUP, "Checking for updates every " + minutes + " minutes.");
    }

    /**
     * Drops removals older than the configured window.
     */
    private void pruneTrash() {

        int days = configuration.get().trash.retentionDays;
        int dropped = removals.prune(days);

        if (dropped > 0) {
            Logger.debug(CatalogAction.SETUP, "Emptied " + dropped + " removals older than "
                    + days + " days from the trash.");
            changed();
        }
    }

    private TrackingDefaults defaults() {
        return configuration.get().defaults();
    }

    /**
     * Searches Modrinth for what runs on any server of the network.
     *
     * <p>Blocks, so it must be called off the main thread.</p>
     */
    public SearchResults search(String query, int limit, int offset, List<Peer> peers) {

        Set<String> loaders = new LinkedHashSet<>();
        Set<String> versions = new LinkedHashSet<>();
        boolean proxy = false;

        for (Peer peer : peers) {

            if (peer.platform() == null) {
                continue;
            }

            loaders.addAll(peer.platform().loaders());
            proxy |= peer.platform().isProxy();

            if (!peer.platform().isProxy() && peer.inventory().serverVersion() != null) {
                versions.add(peer.inventory().serverVersion());
            }
        }

        // A proxy runs plugins for any Minecraft version.
        return projects.search(query, limit, offset, loaders, proxy ? List.of() : versions);
    }

    /**
     * Blocks on Modrinth the first time, so it must be called off the main thread.
     *
     * @return the Minecraft versions Modrinth knows
     */
    public GameVersions gameVersions() {

        if (gameVersions == null) {
            try {
                gameVersions = new GameVersions(modrinth.gameVersions().join());
            } catch (Exception e) {
                // Shown as declared until Modrinth answers.
                return new GameVersions(List.of());
            }
        }

        return gameVersions;
    }

    /**
     * Sends this server's inventory to the network shortly. Changes within {@link #SETTLE} go out
     * together.
     */
    private void changed() {

        Presence current = presence;

        if (current == null || !current.held() || !publishing.compareAndSet(false, true)) {
            return;
        }

        platform.later(() -> {
            publishing.set(false);
            publish(serverName);
        }, SETTLE);
    }

}
