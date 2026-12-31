package top.vulpine.catalog.server;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import top.vulpine.catalog.config.Config;
import top.vulpine.catalog.history.Event;
import top.vulpine.catalog.history.History;
import top.vulpine.catalog.install.InstallException;
import top.vulpine.catalog.install.Installer;
import top.vulpine.catalog.json.Json;
import top.vulpine.catalog.modrinth.model.ModrinthProject;
import top.vulpine.catalog.modrinth.model.ModrinthVersion;
import top.vulpine.catalog.modrinth.model.ReleaseChannel;
import top.vulpine.catalog.platform.ExitTasks;
import top.vulpine.catalog.platform.FakePlatform;
import top.vulpine.catalog.tracking.EnableCheck;
import top.vulpine.catalog.tracking.IgnoreList;
import top.vulpine.catalog.tracking.Library;
import top.vulpine.catalog.tracking.Settings;
import top.vulpine.catalog.tracking.TrackingStore;
import top.vulpine.catalog.tracking.model.TrackedPlugin;
import top.vulpine.catalog.trash.Removals;
import top.vulpine.catalog.trash.TrashBin;
import top.vulpine.catalog.trash.model.TrashEntry;
import top.vulpine.catalog.update.Updates;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("LocalServer")
class LocalServerTest {

    private static final String JAR = "LuckPerms.jar";

    @TempDir
    Path directory;

    private final AtomicInteger changes = new AtomicInteger();

    private FakePlatform platform;
    private TrackedPlugin plugin;
    private Server server;

    @BeforeEach
    void setUp() throws IOException {

        platform = new FakePlatform(directory);
        Config config = new Config();

        TrackingStore tracking = new TrackingStore(directory.resolve("tracked.json"));
        tracking.load();

        plugin = new TrackedPlugin();
        plugin.projectId("P7dR8mSH");
        plugin.name("LuckPerms");
        plugin.versionId("aBc12XyZ");
        plugin.fileName(JAR);
        tracking.put(plugin);
        Files.writeString(directory.resolve(JAR), "jar");

        History history = new History(directory.resolve("history.json"));
        Removals removals = new Removals(platform, new TrashBin(directory.resolve("trash")), tracking,
                config::defaults, Instant.now(), history, new ExitTasks(directory, platform.ownJar()));
        Installer installer = new Installer(platform, null, tracking, removals, config::defaults, history);
        Library library = new Library(platform, null, tracking,
                new IgnoreList(directory.resolve("ignored.json")), config::defaults, () -> true, history);
        Updates updates = new Updates(platform, null, tracking, installer, () -> 0,
                version -> List.of(), missing -> missing, history, () -> true);

        server = new LocalServer(platform, () -> config, tracking, library, updates,
                new EnableCheck(platform, library, history, null), installer, removals,
                new Settings(tracking, config::defaults, history), history, Instant.now(), changes::incrementAndGet);
    }

    @Test
    @DisplayName("finds a plugin by its project id")
    void plugin() {
        assertEquals(plugin, server.plugin("P7dR8mSH"));
        assertNull(server.plugin("unknown"));
    }

    @Test
    @DisplayName("knows its own jar")
    void self() {

        assertFalse(server.isSelf(plugin));
        assertFalse(server.isSelf(null));

        plugin.fileName(platform.ownFileName());
        assertTrue(server.isSelf(plugin));
    }

    @Test
    @DisplayName("a fresh install stops waiting once it is enabled")
    void noticesLoaded() {

        plugin.pendingLoad(true);
        assertTrue(server.plugins().get(0).pendingLoad());

        platform.enabled.add(JAR);
        assertFalse(server.plugins().get(0).pendingLoad());
    }

    @Test
    @DisplayName("a setting is changed, logged and reported")
    void setting() {

        server.setSoak(plugin, 30, "vulpine");

        assertEquals(30, server.plugin("P7dR8mSH").soakMinutes());
        assertEquals("vulpine", server.history().get(0).by());
        assertEquals(1, changes.get());
    }

    @Test
    @DisplayName("a setting that opens other updates checks for them")
    void checksAgain() {

        server.setHeld(plugin, true, "vulpine");
        assertNull(server.checkedAt());

        server.setHeld(plugin, false, "vulpine");
        Instant unheld = server.checkedAt();
        assertNotNull(unheld);

        server.setChannel(plugin, ReleaseChannel.BETA, "vulpine");
        assertNotSame(unheld, server.checkedAt());
        assertEquals(ReleaseChannel.BETA, server.plugin("P7dR8mSH").channel());
    }

    @Test
    @DisplayName("refuses what somebody else changed in the meantime")
    void changedMeanwhile() {

        ModrinthVersion version = Json.gson().fromJson("{\"id\": \"v2\"}", ModrinthVersion.class);
        ModrinthProject project = Json.gson().fromJson("{\"id\": \"P7dR8mSH\", \"title\": \"LuckPerms\"}",
                ModrinthProject.class);

        assertEquals("LuckPerms is already installed.", refused(() -> server.install(List.of(
                new Installer.Pending(project, version, ReleaseChannel.RELEASE, true, null)), "vulpine")));

        server.setHeld(plugin, true, "vulpine");
        assertEquals("LuckPerms is held at its current version.",
                refused(() -> server.stage(plugin, version, Event.UPDATE_STAGED, "vulpine")));

        server.uninstall(plugin, "vulpine");
        assertEquals("It is not installed any more.", refused(() -> server.setHeld(plugin, false, "vulpine")));
        assertEquals("It is not installed any more.", refused(() -> server.uninstall(plugin, "vulpine")));
        assertEquals(1, server.trash().size());
    }

    private static String refused(Executable action) {
        return assertThrows(InstallException.class, action).getMessage();
    }

    @Test
    @DisplayName("a dependency that is already there is left alone")
    void dependencyThere() {

        ModrinthProject project = Json.gson().fromJson("{\"id\": \"P7dR8mSH\"}", ModrinthProject.class);

        server.install(List.of(new Installer.Pending(project, null, ReleaseChannel.RELEASE, false, "Vault")),
                "vulpine");

        assertEquals(List.of(plugin), server.plugins());
        assertEquals(List.of(), server.history());
    }

    @Test
    @DisplayName("a removed plugin goes to the trash and comes back")
    void uninstallAndRestore() {

        server.uninstall(plugin, "vulpine");

        assertTrue(server.plugins().isEmpty());
        assertEquals(1, server.trash().size());
        assertFalse(Files.exists(directory.resolve(JAR)));

        assertTrue(server.restore(server.trash().get(0), "vulpine"));

        assertEquals(1, server.plugins().size());
        assertTrue(server.trash().isEmpty());
        assertTrue(Files.exists(directory.resolve(JAR)));
        assertEquals(2, changes.get());
    }

    @Test
    @DisplayName("a removal restored twice is refused")
    void restoredTwice() {

        server.uninstall(plugin, "vulpine");
        TrashEntry entry = server.trash().get(0);
        server.restore(entry, "vulpine");

        assertThrows(InstallException.class, () -> server.restore(entry, "vulpine"));
    }

    @Test
    @DisplayName("emptying the trash deletes every removal")
    void emptyTrash() {

        server.uninstall(plugin, "vulpine");

        assertEquals(1, server.emptyTrash("vulpine"));
        assertTrue(server.trash().isEmpty());
    }

}
