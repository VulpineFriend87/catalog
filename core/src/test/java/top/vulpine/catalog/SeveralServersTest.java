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
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code /catalog on lobby and proxy} with this server, one that answers and one that only published itself.
 */
@DisplayName("/catalog on several servers")
class SeveralServersTest {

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

    private List<String> complete(String line) {
        return console.lamp().autoCompleter().complete(console, line);
    }

    @Test
    @DisplayName("the list only holds the chosen servers and its buttons stay on them")
    void list() {

        installVia(lobby);
        installVia(proxy);
        String shown = console.run("catalog on proxy and survival list");

        assertTrue(shown.contains("Catalog · proxy, survival  2 plugins · 1 to update"), shown);
        assertTrue(shown.contains("  ViaVersion  proxy\n"), shown);
        assertTrue(shown.contains("  LuckPerms [/catalog on proxy and survival update luckperms]  survival\n"), shown);
        assertTrue(shown.contains("[/catalog on proxy and survival update all] [/catalog on proxy and survival history]"),
                shown);

        assertEquals(shown, console.run("catalog on proxy and survival"));
        assertTrue(console.run("catalog on proxy and survival list --held").contains("Filters: held"));
    }

    @Test
    @DisplayName("a change stays on the chosen servers")
    void change() {

        installVia(lobby);
        installVia(proxy);

        assertEquals("\nproxy  ViaVersion held at this version",
                console.run("catalog on proxy and survival hold viaversion"));
        assertFalse(lobby.getLocal().plugin(VIA).isPinned());

        assertEquals("\nlobby  ViaVersion held at this version\nproxy  ViaVersion held at this version",
                console.run("catalog on proxy and lobby hold viaversion"));

        // The next command is about every server again.
        assertTrue(console.run("catalog on all list").contains("all servers  2 plugins"));
    }

    @Test
    @DisplayName("a button on the list stays on the chosen servers")
    void press() {

        installVia(proxy);
        console.player = true;
        console.run("catalog on proxy and survival list");
        String shown = console.press("/catalog on proxy and survival history");

        assertTrue(shown.contains("Catalog · proxy, survival  history"), shown);
        assertFalse(shown.contains("lobby"), shown);
    }

    @Test
    @DisplayName("a server named twice counts once")
    void repeated() {

        installVia(proxy);

        assertEquals(console.run("catalog on proxy list"), console.run("catalog on proxy and proxy list"));
        assertTrue(console.run("catalog on proxy and survival and proxy").contains("Catalog · proxy, survival  "));
    }

    @Test
    @DisplayName("refuses unknown servers and commands for one server")
    void refused() {

        assertEquals("\nnowhere is not on the network", console.run("catalog on proxy and nowhere list"));
        assertEquals("\nnowhere is not on the network", console.run("catalog on nowhere and proxy list"));
        assertEquals("\nall is not on the network", console.run("catalog on proxy and all list"));
        assertEquals("\nNot available on several servers", console.run("catalog on proxy and survival trash"));
        assertFalse(console.run("catalog on proxy and survival nonsense").contains("Catalog ·"));
        assertFalse(console.run("catalog on proxy and").contains("Catalog ·"));
    }

    @Test
    @DisplayName("each chosen server needs the permission")
    void permissions() {

        installVia(proxy);
        console.nodes = List.of("on.proxy", "on.survival.list");

        String shown = console.run("catalog on proxy and survival list");
        assertTrue(shown.contains("ViaVersion") && shown.contains("LuckPerms ↑"), shown);
        assertFalse(shown.contains("update") && shown.contains("[/catalog on proxy and survival"), shown);

        assertEquals("\nNo permission on survival", console.run("catalog on proxy and survival hold viaversion"));
        assertEquals("\nNo permission on lobby", console.run("catalog on proxy and lobby list"));
        assertFalse(proxy.getLocal().plugin(VIA).isPinned());

        assertEquals(List.of("survival"), complete("catalog on proxy and "));
        assertEquals(List.of("list"), complete("catalog on proxy and survival "));
    }

    @Test
    @DisplayName("completes the servers left, the commands and what the servers hold")
    void completion() {

        installVia(lobby);
        installVia(proxy);
        lobby.peers();

        assertEquals(List.of("lobby", "survival"), complete("catalog on proxy and "));
        assertEquals(List.of("survival"), complete("catalog on proxy and su"));
        assertEquals(List.of("survival"), complete("catalog on proxy and lobby and "));

        List<String> next = complete("catalog on proxy and lobby ");
        assertTrue(next.containsAll(List.of("and", "list", "update", "hold")), next.toString());
        assertFalse(next.contains("trash"), next.toString());
        assertEquals(List.of("list"), complete("catalog on proxy and lobby li"));
        assertFalse(complete("catalog on proxy and lobby and survival ").contains("and"));

        assertEquals(List.of("ViaVersion"), complete("catalog on proxy and lobby channel "));
        assertEquals(List.of("LuckPerms"), complete("catalog on proxy and survival channel Lu"));

        TrackedPlugin voice = proxy.getLocal().plugin(VIA);
        voice.name("Simple Voice Chat");
        proxy.getLocal().setSoak(voice, 60, "Vulpine");
        lobby.peers();

        assertEquals(List.of("\"Simple Voice Chat\""), complete("catalog on proxy and survival channel \"Si"));
        assertEquals(List.of("Voice Chat\""), complete("catalog on proxy and survival channel \"Simple V"));
    }

}
