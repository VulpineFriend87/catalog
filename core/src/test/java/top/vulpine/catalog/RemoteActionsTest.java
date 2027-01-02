package top.vulpine.catalog;

import net.kyori.adventure.text.logger.slf4j.ComponentLogger;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import top.vulpine.catalog.command.navigation.ClickContext;
import top.vulpine.catalog.config.Config;
import top.vulpine.catalog.modrinth.model.ReleaseChannel;
import top.vulpine.catalog.network.MemoryNetwork;
import top.vulpine.catalog.network.SignedNetwork;
import top.vulpine.catalog.platform.FakePlatform;
import top.vulpine.catalog.tracking.model.TrackedPlugin;
import top.vulpine.commons.log.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Actions sent from one Catalog to another over a network in memory.
 */
@DisplayName("actions with /catalog on")
class RemoteActionsTest {

    private static final String PROJECT = "Vebnzrzj";

    private final MemoryNetwork network = new MemoryNetwork();

    @TempDir
    private Path directory;

    private Catalog survival;

    private Catalog lobby;

    private TestConsole console;

    @BeforeAll
    static void logger() {
        Logger.builder().logger(ComponentLogger.logger("Catalog")).build();
    }

    @BeforeEach
    void setUp() throws IOException {
        survival = join("survival");
        lobby = join("lobby");
        console = new TestConsole(lobby);
    }

    /**
     * A Catalog with LuckPerms installed.
     */
    private Catalog join(String name) throws IOException {

        Path folder = Files.createDirectories(directory.resolve(name));
        Files.writeString(folder.resolve("LuckPerms.jar"), "jar");

        Catalog catalog = new Catalog(new FakePlatform(folder), Config::new);
        assertTrue(catalog.load());

        TrackedPlugin plugin = new TrackedPlugin();
        plugin.projectId(PROJECT);
        plugin.name("LuckPerms");
        plugin.slug("luckperms");
        plugin.versionId("v1");
        plugin.fileName("LuckPerms.jar");
        catalog.getTracking().put(plugin);

        catalog.join(new SignedNetwork(network, "a-secret-every-server-shares"), name);
        return catalog;
    }

    private static TrackedPlugin luckPerms(Catalog catalog) {
        return catalog.getLocal().plugin(PROJECT);
    }

    @Test
    @DisplayName("a setting changes there and not here")
    void settings() {

        assertTrue(console.run("catalog on survival channel luckperms beta").contains("LuckPerms"));
        assertEquals(ReleaseChannel.BETA, luckPerms(survival).channel());
        assertEquals(ReleaseChannel.RELEASE, luckPerms(lobby).channel());
        assertEquals("CONSOLE", survival.getLocal().history().get(0).by());
        assertEquals(List.of(), lobby.getLocal().history());

        console.run("catalog on survival soak luckperms 2h");
        assertEquals(120, luckPerms(survival).soakMinutes());

        console.run("catalog on survival hold luckperms");
        assertTrue(luckPerms(survival).isPinned());
        console.run("catalog on survival unhold luckperms");
        assertFalse(luckPerms(survival).isPinned());
    }

    @Test
    @DisplayName("the list and an update have the server check for updates there and not here")
    void checks() {

        console.run("catalog on survival list");
        Instant listed = survival.getLocal().checkedAt();
        assertNotNull(listed);
        assertNull(lobby.getLocal().checkedAt());

        assertEquals("\nLuckPerms is already up to date", console.run("catalog on survival update luckperms"));
        assertNotEquals(listed, survival.getLocal().checkedAt());
        assertNull(lobby.getLocal().checkedAt());
    }

    @Test
    @DisplayName("a button redraws its screen as the server is now")
    void redraw() {

        console.player = true;
        console.run("catalog on survival settings luckperms");
        String shown = console.press("/catalog on survival channel luckperms beta");

        assertTrue(shown.contains("LuckPerms · survival  settings") && shown.contains("· beta"), shown);
        assertTrue(console.clicks.stream().allMatch(click ->
                ClickContext.strip(click).startsWith("/catalog on survival ")), console.clicks.toString());
    }

    @Test
    @DisplayName("a plugin is removed there and put back with Undo")
    void uninstall() {

        console.player = true;
        console.run("catalog on survival uninstall luckperms");

        assertFalse(Files.exists(directory.resolve("survival/LuckPerms.jar")));
        assertTrue(Files.exists(directory.resolve("lobby/LuckPerms.jar")));
        assertEquals(1, survival.getLocal().trash().size());

        String undo = console.clicks.stream().map(ClickContext::strip)
                .filter(click -> click.contains("trash restore")).findFirst().orElseThrow();
        assertTrue(undo.startsWith("/catalog on survival trash restore "), undo);
        console.press(undo);

        assertTrue(Files.exists(directory.resolve("survival/LuckPerms.jar")));
        assertEquals("LuckPerms", luckPerms(survival).displayName());
    }

    @Test
    @DisplayName("a confirmation for one server does not count on another")
    void confirmation() {

        console.run("catalog uninstall luckperms");
        console.run("catalog on survival uninstall luckperms");

        assertTrue(console.run("catalog trash delete all").contains("Empty the trash"));
        String asked = console.run("catalog on survival trash delete all");
        assertTrue(asked.contains("Empty the trash · survival"), asked);
        assertEquals(1, survival.getLocal().trash().size());

        console.run("catalog on survival trash delete all");
        assertEquals(0, survival.getLocal().trash().size());
        assertEquals(1, lobby.getLocal().trash().size());
    }

    @Test
    @DisplayName("without the permission nothing is sent")
    void permission() {

        console.nodes = List.of("command", "on.survival.list");

        assertEquals("\nNo permission on survival", console.run("catalog on survival uninstall luckperms"));
        assertEquals(List.of(), network.sent);
    }

    @Test
    @DisplayName("what the server refuses is shown to the sender")
    void refused() {

        // Removed there after the sender last looked.
        String before = network.inventories.get("survival");
        survival.getLocal().uninstall(luckPerms(survival), "Vulpine");
        network.inventories.put("survival", before);

        assertEquals("\nIt is not installed any more.", console.run("catalog on survival hold luckperms"));
    }

}
