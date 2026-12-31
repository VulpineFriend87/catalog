package top.vulpine.catalog;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.kyori.adventure.text.logger.slf4j.ComponentLogger;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import top.vulpine.catalog.command.service.JoinNews;
import top.vulpine.catalog.config.Config;
import top.vulpine.catalog.network.MemoryNetwork;
import top.vulpine.catalog.platform.FakePlatform;
import top.vulpine.catalog.tracking.model.TrackedPlugin;
import top.vulpine.catalog.update.model.ServerPlatform;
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
 * The join notice with a lobby that holds nothing and a survival server that has news.
 */
@DisplayName("Join notice")
class JoinNewsTest {

    private static final String BUTTONS =
            "  [/catalog on all update all] [/catalog on all list] [/catalog on all history]";

    private static final String OPEN = "  1 waiting for a restart  LuckPerms (survival)\n"
            + "  1 available  LuckPerms (survival)\n";

    private final MemoryNetwork network = new MemoryNetwork();

    @TempDir
    private Path directory;

    private JsonObject survival;

    private Catalog lobby;

    private JoinNews news;

    private TestConsole player;

    @BeforeAll
    static void logger() {
        Logger.builder().logger(ComponentLogger.logger("Catalog")).build();
    }

    @BeforeEach
    void setUp() throws IOException {

        try (InputStream in = getClass().getResourceAsStream("/inventory-protocol-1.json")) {
            survival = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }

        publish("survival");
        lobby = join("lobby", ServerPlatform.PAPER);
        news = new JoinNews(lobby);
        player = new TestConsole(lobby);
        player.nodes = List.of("notify", "command", "on");
    }

    private void publish(String name) {
        network.names.add(name);
        network.inventories.put(name, survival.toString());
    }

    private Catalog join(String name, ServerPlatform type) throws IOException {
        Catalog catalog = load(name, type);
        catalog.join(network, name);
        return catalog;
    }

    private Catalog load(String name, ServerPlatform type) throws IOException {
        FakePlatform platform = new FakePlatform(Files.createDirectories(directory.resolve(name)));
        platform.type = type;
        Catalog catalog = new Catalog(platform, Config::new);
        assertTrue(catalog.load());
        return catalog;
    }

    /**
     * @return what the player is sent when they join a server
     */
    private String greet(JoinNews server) {
        player.lines.clear();
        server.greet(player, () -> true);
        return String.join("\n", player.lines);
    }

    @Test
    @DisplayName("the first server tells about all of them")
    void first() {
        assertEquals("\nCatalog · network  updates\n  1 did not enable  LuckPerms (survival)\n" + OPEN + BUTTONS,
                greet(news));
    }

    @Test
    @DisplayName("a plugin is counted once with its servers after it")
    void servers() {

        for (String name : List.of("creative", "minigames", "skyblock")) {
            publish(name);
        }

        String shown = greet(news);
        assertTrue(shown.contains("  1 available  LuckPerms (creative, minigames, skyblock and 1 more)\n"), shown);
    }

    @Test
    @DisplayName("a switch only tells what is new")
    void switched() throws IOException {

        greet(news);
        news.left("CONSOLE");

        JoinNews hub = new JoinNews(join("hub", ServerPlatform.PAPER));
        assertEquals("", greet(hub));

        // Survival restarts with an update applied.
        JsonObject state = survival.getAsJsonObject("state");
        state.add("applied", state.get("plugins"));
        state.add("failures", new JsonArray());
        state.addProperty("started_at", "2026-12-31T10:00:00Z");
        publish("survival");
        hub.left("CONSOLE");

        String shown = greet(news);
        assertTrue(shown.contains("  1 applied  LuckPerms (survival)\n"), shown);
        assertFalse(shown.contains("available") || shown.contains("update all"), shown);
    }

    @Test
    @DisplayName("open updates are repeated after a login and news are not")
    void login() throws IOException {

        greet(news);
        news.left("CONSOLE");
        new JoinNews(join("proxy", ServerPlatform.VELOCITY)).greet(player, () -> true);

        assertEquals("\nCatalog · network  updates\n" + OPEN + BUTTONS, greet(news));
    }

    @Test
    @DisplayName("who left before the notice is told by the next server")
    void tooFast() {

        news.greet(player, () -> false);
        news.left("CONSOLE");

        assertTrue(greet(news).contains("available"));
    }

    @Test
    @DisplayName("a server that stops counts its players as told")
    void stop() {

        greet(news);
        news.stop();

        assertEquals("", greet(news));
    }

    @Test
    @DisplayName("the proxy leaves it to the servers behind it")
    void proxy() throws IOException {

        Catalog proxy = join("proxy", ServerPlatform.VELOCITY);
        waiting(proxy);
        assertEquals("", greet(new JoinNews(proxy)));

        network.names.removeAll(List.of("lobby", "survival"));
        String shown = greet(new JoinNews(proxy));
        assertTrue(shown.startsWith("\nCatalog · proxy  updates\n  1 waiting for a restart  ViaVersion\n"), shown);
    }

    @Test
    @DisplayName("only servers the player may list are told about")
    void permissions() {

        player.nodes = List.of("notify", "command");
        assertEquals("", greet(news));

        player.nodes = List.of("notify", "command", "on.survival.list");
        news.left("CONSOLE");
        network.left.clear();

        String shown = greet(news);
        assertTrue(shown.contains("available"), shown);
        assertTrue(shown.endsWith("\n  [/catalog on all list] [/catalog on all history]"), shown);
    }

    @Test
    @DisplayName("an offline server is left out")
    void offline() {
        network.names.remove("survival");
        assertEquals("", greet(news));
    }

    @Test
    @DisplayName("without a network it is about this server alone")
    void alone() throws IOException {

        Catalog alone = load("alone", ServerPlatform.PAPER);
        JoinNews here = new JoinNews(alone);

        alone.getLocal().refreshUpdates();
        waiting(alone);

        String expected = "\nCatalog  updates\n  1 waiting for a restart  ViaVersion\n"
                + "  [/catalog list] [/catalog history]";
        assertEquals(expected, greet(here));

        here.left("CONSOLE");
        assertEquals(expected, greet(here));
    }

    @Test
    @DisplayName("without a network nothing is told before the first update check")
    void unchecked() throws IOException {
        Catalog alone = load("alone", ServerPlatform.PAPER);
        waiting(alone);
        assertEquals("", greet(new JoinNews(alone)));
    }

    /**
     * Gives a server a plugin that waits for a restart.
     */
    private static void waiting(Catalog catalog) {

        TrackedPlugin plugin = new TrackedPlugin();
        plugin.projectId("P1OZGk5p");
        plugin.name("ViaVersion");
        plugin.fileName("ViaVersion.jar");
        plugin.pendingRestart(true);
        catalog.getTracking().put(plugin);
    }

}
