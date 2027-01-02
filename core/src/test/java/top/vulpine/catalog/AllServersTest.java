package top.vulpine.catalog;

import net.kyori.adventure.text.logger.slf4j.ComponentLogger;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import top.vulpine.catalog.command.navigation.ClickContext;
import top.vulpine.catalog.config.Config;
import top.vulpine.catalog.network.MemoryNetwork;
import top.vulpine.catalog.platform.FakePlatform;
import top.vulpine.catalog.tracking.model.TrackedPlugin;
import top.vulpine.commons.log.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code /catalog on all} with this server, one that answers and one that only published itself.
 */
@DisplayName("/catalog on all")
class AllServersTest {

    private static final String VIA = "P1OZGk5p";

    private final MemoryNetwork network = new MemoryNetwork();

    @TempDir
    private Path directory;

    private Catalog lobby;

    private Catalog proxy;

    private TestConsole console;

    @BeforeAll
    static void logger() {
        Logger.builder().logger(ComponentLogger.logger("Catalog")).build();
    }

    @BeforeEach
    void setUp() throws IOException {

        lobby = join("lobby");
        proxy = join("proxy");

        // Has LuckPerms with an update.
        try (InputStream in = getClass().getResourceAsStream("/inventory-protocol-1.json")) {
            network.inventories.put("survival", new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }

        network.names.add("survival");
        network.refuse("survival", "Not running");
        lobby.peers();
        console = new TestConsole(lobby);
    }

    /**
     * A Catalog on the network that starts with nothing installed.
     */
    private Catalog join(String name) throws IOException {
        Catalog catalog = new Catalog(new FakePlatform(Files.createDirectories(directory.resolve(name))), Config::new);
        assertTrue(catalog.load());
        catalog.join(network, name);
        return catalog;
    }

    /**
     * Gives a server ViaVersion.
     */
    private static void installVia(Catalog catalog) {

        TrackedPlugin plugin = new TrackedPlugin();
        plugin.projectId(VIA);
        plugin.name("ViaVersion");
        plugin.slug("viaversion");
        plugin.versionId("v1");
        plugin.versionNumber("5.0.0");
        plugin.fileName("ViaVersion.jar");
        catalog.getTracking().put(plugin);

        // Any change publishes it.
        catalog.getLocal().setSoak(plugin, 30, "Vulpine");
    }

    @Test
    @DisplayName("the plugins of every server are one list")
    void list() {

        installVia(proxy);
        String shown = console.run("catalog on all list");

        assertTrue(shown.contains("Catalog · all servers  2 plugins · 1 to update"), shown);
        assertTrue(shown.contains("  LuckPerms [/catalog on all update luckperms]  survival\n"), shown);
        assertTrue(shown.contains("  ViaVersion  proxy\n"), shown);
        assertTrue(shown.endsWith("  [/catalog on all update all] [/catalog on all history] [/catalog network]"), shown);
        assertEquals(shown, console.run("catalog on all"));

        String held = console.run("catalog on all list --held");
        assertTrue(held.contains("Filters: held") && held.contains("LuckPerms"), held);
        assertFalse(held.contains("ViaVersion"), held);
    }

    @Test
    @DisplayName("a name opens the plugin and its servers open the servers page")
    void clicks() {

        console.player = true;
        console.run("catalog on all list");

        assertEquals(List.of("/catalog on survival info luckperms", "/catalog on all update luckperms",
                        "/catalog servers luckperms", "/catalog on all update all", "/catalog on all history",
                        "/catalog network"),
                console.clicks.stream().map(ClickContext::strip).toList());
    }

    @Test
    @DisplayName("an offline server is listed without its updates")
    void offlineList() {

        network.names.remove("survival");
        String shown = console.run("catalog on all list");

        assertTrue(shown.contains("  LuckPerms ↑  survival\n"), shown);
        assertFalse(shown.contains("update all"), shown);
    }

    @Test
    @DisplayName("a setting changes on every server that has the plugin")
    void settings() {

        installVia(lobby);
        installVia(proxy);

        assertEquals("\nlobby  ViaVersion held at this version\nproxy  ViaVersion held at this version",
                console.run("catalog on all hold viaversion"));
        assertTrue(lobby.getLocal().plugin(VIA).isPinned());
        assertTrue(proxy.getLocal().plugin(VIA).isPinned());

        console.run("catalog on all soak viaversion 2h");
        console.run("catalog on all channel viaversion beta");
        console.run("catalog on all auto viaversion on");
        console.run("catalog on all unhold viaversion");

        for (Catalog catalog : List.of(lobby, proxy)) {
            TrackedPlugin plugin = catalog.getLocal().plugin(VIA);
            assertEquals(120, plugin.soakMinutes());
            assertEquals("beta", plugin.channel().apiName());
            assertTrue(plugin.autoUpdate());
            assertFalse(plugin.isPinned());
        }

        assertEquals("\nNo plugin found for vault", console.run("catalog on all hold vault"));
    }

    @Test
    @DisplayName("an offline server is named and the others go on")
    void offline() {

        installVia(lobby);
        installVia(proxy);
        network.names.remove("proxy");

        assertEquals("\nlobby  ViaVersion held at this version\nproxy is offline",
                console.run("catalog on all hold viaversion"));
        assertFalse(proxy.getLocal().plugin(VIA).isPinned());

    }

    @Test
    @DisplayName("the list has every server check for updates first")
    void checks() {

        installVia(lobby);
        installVia(proxy);
        console.run("catalog on all list --held");
        Instant first = proxy.getLocal().checkedAt();

        assertNotNull(first);
        assertNotNull(lobby.getLocal().checkedAt());
        assertEquals(first, lobby.peers().stream().filter(peer -> peer.name().equals("proxy")).findFirst()
                .orElseThrow().state().checkedAt());
    }

    @Test
    @DisplayName("a server that cannot check is not up to date")
    void unchecked() {
        assertEquals("\nsurvival  Not running", console.run("catalog on all update luckperms"));
    }

    @Test
    @DisplayName("updating answers for each server")
    void update() {

        network.names.removeAll(List.of("proxy", "survival"));

        assertEquals("\nsurvival is offline", console.run("catalog on all update luckperms"));
        assertEquals("\nlobby  Nothing to update\nproxy is offline\nsurvival is offline",
                console.run("catalog on all update all"));
    }

    @Test
    @DisplayName("the history of every server is one log")
    void history() {

        installVia(lobby);
        installVia(proxy);
        String shown = console.run("catalog on all history");

        assertTrue(shown.contains("Catalog · all servers  history"), shown);
        assertTrue(shown.contains("ViaVersion  soak set to 30m  lobby"), shown);
        assertTrue(shown.contains("LuckPerms  update downloaded  survival"), shown);
        assertTrue(shown.indexOf("30m  proxy") < shown.indexOf("30m  lobby"), shown);
        assertTrue(shown.indexOf("30m  lobby") < shown.indexOf("LuckPerms"), shown);

        String narrowed = console.run("catalog on all history --plugin luckperms --event update");
        assertTrue(narrowed.contains("Filters: luckperms, update"), narrowed);
        assertFalse(narrowed.contains("ViaVersion"), narrowed);
    }

    @Test
    @DisplayName("only the servers with the permission are covered")
    void permissions() {

        installVia(lobby);
        installVia(proxy);
        console.nodes = List.of("on.proxy", "on.survival.list");

        String shown = console.run("catalog on all list");
        assertTrue(shown.contains("  ViaVersion  proxy\n"), shown);
        // Seen on survival, but not updated from here.
        assertTrue(shown.contains("  LuckPerms ↑  survival\n"), shown);
        assertFalse(shown.contains("update all"), shown);
        assertTrue(shown.contains("[/catalog on all history]"), shown);

        String log = console.run("catalog on all history");
        assertFalse(log.contains("lobby") || log.contains("survival"), log);

        assertEquals("\nproxy  ViaVersion held at this version", console.run("catalog on all hold viaversion"));
        assertFalse(lobby.getLocal().plugin(VIA).isPinned());

        console.nodes = List.of("on.survival.list");
        assertFalse(console.run("catalog on all list").contains("history"));
        assertTrue(console.run("catalog on all hold luckperms").contains("permission"));
        assertTrue(network.sent.stream().filter(sent -> sent.server().equals("survival"))
                .allMatch(sent -> sent.message().contains("REFRESH_UPDATES")));
    }

    @Test
    @DisplayName("the other commands need one server")
    void oneServer() {
        for (String command : List.of("trash", "info luckperms", "uninstall luckperms", "install luckperms")) {
            assertEquals("\nNot available on all servers", console.run("catalog on all " + command), command);
        }
    }

    @Test
    @DisplayName("completes with what the servers hold")
    void completion() {

        installVia(lobby);
        installVia(proxy);
        lobby.peers();

        assertEquals(List.of("ViaVersion"), console.lamp().autoCompleter().complete(console, "catalog on all channel Via"));
        assertEquals(List.of("all", "LuckPerms"), console.lamp().autoCompleter().complete(console, "catalog on all update "));

        console.nodes = List.of("on.proxy", "on.survival.list");
        assertEquals(List.of("ViaVersion"), console.lamp().autoCompleter().complete(console, "catalog on all channel "));
    }

    @Test
    @DisplayName("the network page opens the list")
    void networkPage() {

        assertTrue(console.run("catalog network").contains("[/catalog list] [/catalog on all list]"));

        console.nodes = List.of("command.network");
        assertFalse(console.run("catalog network").contains("on all"));
    }

}
