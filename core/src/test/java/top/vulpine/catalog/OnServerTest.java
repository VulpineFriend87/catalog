package top.vulpine.catalog;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import net.kyori.adventure.text.logger.slf4j.ComponentLogger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import revxrsal.commands.Lamp;
import revxrsal.commands.brigadier.BrigadierConverter;
import revxrsal.commands.brigadier.BrigadierParser;
import revxrsal.commands.brigadier.types.ArgumentTypes;
import revxrsal.commands.command.CommandActor;
import revxrsal.commands.command.ExecutableCommand;
import revxrsal.commands.node.ParameterNode;
import top.vulpine.catalog.command.Commands;
import top.vulpine.catalog.command.navigation.ClickContext;
import top.vulpine.catalog.config.Config;
import top.vulpine.catalog.network.MemoryNetwork;
import top.vulpine.catalog.platform.FakePlatform;
import top.vulpine.commons.log.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code /catalog on} against a network in memory.
 */
@DisplayName("/catalog on")
class OnServerTest {

    private final MemoryNetwork network = new MemoryNetwork();

    private TestConsole console;

    private Lamp<CommandActor> lamp;

    private Catalog catalog;

    /** The tree the client completes and checks a line against. */
    private final CommandDispatcher<CommandActor> brigadier = new CommandDispatcher<>();

    @BeforeAll
    static void logger() {
        Logger.builder().logger(ComponentLogger.logger("Catalog")).build();
    }

    @BeforeEach
    void setUp() throws IOException {

        try (InputStream in = getClass().getResourceAsStream("/inventory-protocol-1.json")) {
            network.inventories.put("survival", new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }

        // The name of this server is taken. It only reads.
        network.names.addAll(List.of("survival", "lobby"));

        // Never started. Only the network is there.
        catalog = new Catalog(new FakePlatform(Path.of("")), Config::new);
        catalog.join(network, "lobby");

        console = new TestConsole(catalog);
        lamp = console.lamp();

        BrigadierParser<CommandActor, CommandActor> parser = new BrigadierParser<>(new BrigadierConverter<>() {

            @Override
            public @NotNull ArgumentType<?> getArgumentType(@NotNull ParameterNode<CommandActor, ?> parameter) {
                return ArgumentTypes.<CommandActor>builder().build().type(parameter);
            }

            @Override
            public @NotNull CommandActor createActor(@NotNull CommandActor sender, @NotNull Lamp<CommandActor> lamp) {
                return sender;
            }
        });

        for (ExecutableCommand<CommandActor> command : lamp.registry()) {
            BrigadierParser.addChild(brigadier.getRoot(), parser.createNode(command));
        }
    }

    private List<String> suggested(String line) {
        return brigadier.getCompletionSuggestions(brigadier.parse(line, console)).join().getList().stream()
                .map(Suggestion::getText).toList();
    }

    private void rejected(String line) {
        console.lines.clear();
        assertThrows(CommandSyntaxException.class, () -> brigadier.execute(line, console), line);
        assertEquals(List.of(), console.lines, line);
    }

    private String run(String line) {
        return console.run(line);
    }

    private List<String> complete(String line) {
        return lamp.autoCompleter().complete(console, line);
    }

    @Test
    @DisplayName("shows another server's plugins with its actions")
    void list() {

        String shown = run("catalog on survival list");

        assertTrue(shown.contains("Catalog · survival"), shown);
        assertTrue(shown.contains("LuckPerms"), shown);
        assertTrue(shown.contains("WorldEdit"), shown);
        assertTrue(shown.contains("/catalog on survival history"), shown);
        assertTrue(shown.contains("[/catalog network]"), shown);
        assertTrue(shown.contains("[/catalog on survival update all]"), shown);
        assertTrue(shown.contains("[/catalog on survival track WorldEdit.jar]"), shown);
        assertFalse(shown.contains("Offline"), shown);

        assertEquals(shown, run("catalog on survival"));
    }

    @Test
    @DisplayName("flags reach the command")
    void flags() {

        String shown = run("catalog on survival list --held --updates");

        assertTrue(shown.contains("Filters: updates, held"), shown);
        assertFalse(shown.contains("WorldEdit"), shown);
    }

    @Test
    @DisplayName("shows history, trash and settings")
    void otherScreens() {

        assertTrue(run("catalog on survival history --plugin luckperms").contains("update downloaded"));

        String trash = run("catalog on survival trash");
        assertTrue(trash.contains("Vault") && trash.contains("Deleted after 30 days."), trash);
        assertTrue(trash.contains("/catalog on survival trash restore"), trash);
        assertTrue(trash.contains("/catalog on survival trash delete all"), trash);

        String settings = run("catalog on survival settings luckperms");
        assertTrue(settings.contains("LuckPerms · survival") && settings.contains("Soak"), settings);
        assertTrue(settings.contains("/catalog on survival untrack luckperms"), settings);
        assertTrue(settings.contains("/catalog on survival info luckperms"), settings);
    }

    @Test
    @DisplayName("every button on another server's screen stays on that server")
    void buttons() {

        console.player = true;

        for (String line : List.of("list", "list --held", "history", "trash", "settings luckperms")) {

            run("catalog on survival " + line);
            assertFalse(console.clicks.isEmpty(), line);

            for (String click : console.clicks) {
                String command = ClickContext.strip(click);
                assertTrue(command.startsWith("/catalog on survival ") || command.equals("/catalog network"),
                        line + " offers " + command);
            }
        }
    }

    /**
     * @return whether the line got past the permissions
     */
    private boolean permitted(String line) {

        boolean accepted = accepted(line);

        // This server has nothing to show in a test.
        if (accepted && !line.contains(" on ")) {
            return true;
        }

        String shown = run(line);
        boolean refused = shown.contains("No permission on") || shown.contains("do not have permission")
                || shown.contains("Too many arguments");

        // What Brigadier hides is refused when it is dispatched anyway.
        assertTrue(accepted || refused, line + "\n" + shown);
        return !refused;
    }

    @Test
    @DisplayName("the permissions of this server and of the others are apart")
    void permissions() {

        console.nodes = List.of("command.list", "on.survival.list");
        assertTrue(permitted("catalog list"));
        assertTrue(permitted("catalog on survival list"));
        assertTrue(permitted("catalog on survival"));
        assertFalse(permitted("catalog trash"));
        assertFalse(permitted("catalog on survival trash"));

        // Everything on survival and nothing here.
        console.nodes = List.of("on.survival");
        for (String line : List.of("list", "trash", "history", "settings luckperms")) {
            assertFalse(permitted("catalog " + line), line);
            assertTrue(permitted("catalog on survival " + line), line);
        }
        assertTrue(permitted("catalog"));

        // The name of this server changes nothing.
        network.inventories.put("lobby", network.inventories.get("survival").replace("\"survival\"", "\"lobby\""));
        catalog.peers();
        console.nodes = List.of("on.survival", "on.lobby");
        assertEquals("\nNo permission on lobby", run("catalog on lobby list"));

        console.nodes = List.of("command");
        assertTrue(permitted("catalog list"));
        assertFalse(permitted("catalog on survival list"));
        assertFalse(permitted("catalog on nowhere list"));

        console.nodes = List.of();
        assertFalse(permitted("catalog"));
        assertFalse(permitted("catalog on survival list"));
    }

    @Test
    @DisplayName("one server's permissions say nothing about another")
    void permissionsOfEachServer() {

        network.inventories.put("proxy", network.inventories.get("survival").replace("\"survival\"", "\"proxy\""));
        catalog.peers();

        console.nodes = List.of("on.survival", "on.proxy.trash");

        assertEquals(List.of("all", "proxy", "survival"), complete("catalog on "));
        assertEquals("\nNo permission on proxy", run("catalog on proxy list"));
        assertTrue(permitted("catalog on proxy trash"));
        assertEquals("\nNo permission on proxy", run("catalog on proxy info luckperms"));

        // Nothing leaks through completion.
        assertEquals(List.of(), complete("catalog on proxy info "));
        assertEquals(List.of(), suggested("catalog on proxy info "));
        assertEquals(List.of("LuckPerms"), complete("catalog on survival info Lu"));

        // Brigadier replaces everything after the first "and".
        assertEquals(List.of("proxy"), suggested("catalog on survival and "));
        console.nodes = List.of("on");
        assertEquals(List.of("proxy list"), suggested("catalog on survival and proxy li"));

        console.nodes = List.of("on.survival");
        assertEquals(List.of("all", "survival"), complete("catalog on "));
        assertEquals(List.of("all", "survival"), suggested("catalog on "));
        assertEquals(List.of("on"), complete("catalog o"));

        console.nodes = List.of("command.info");
        assertEquals(List.of(), complete("catalog o"));
        assertEquals(List.of(), suggested("catalog on "));

        // One command after all is enough to reach it.
        console.nodes = List.of("on.survival.history");
        assertTrue(permitted("catalog on all history"));
        assertFalse(permitted("catalog on all list"));
    }

    @Test
    @DisplayName("an offline server is shown as it was")
    void offline() {

        network.names.clear();
        String shown = run("catalog on survival list");

        assertTrue(shown.contains("Offline. Last seen"), shown);
        assertTrue(shown.contains("LuckPerms"), shown);

        console.player = true;

        for (String line : List.of("list", "trash", "settings luckperms")) {

            run("catalog on survival " + line);

            for (String click : console.clicks) {
                assertFalse(Commands.PERMISSIONS.acts(click), line + " offers " + click);
            }
        }

        for (String line : List.of("uninstall luckperms", "hold luckperms", "update all", "trash delete all",
                "install luckperms")) {
            assertEquals("\nsurvival is offline", run("catalog on survival " + line), line);
        }

        assertEquals(List.of(), network.sent);
    }

    @Test
    @DisplayName("refuses unknown servers and other protocols")
    void refused() {

        assertTrue(run("catalog on nowhere list").contains("nowhere is not on the network"));

        network.inventories.computeIfPresent("survival",
                (name, json) -> json.replace("\"protocol\": 1", "\"protocol\": 2"));
        assertTrue(run("catalog on survival list").contains("survival runs Catalog 1.0.0, not compatible"));
    }

    @Test
    @DisplayName("completes with what the other server holds")
    void completion() {

        assertEquals(List.of("survival"), complete("catalog on su"));
        assertEquals(List.of("LuckPerms"), complete("catalog on survival info Lu"));
        assertEquals(List.of("luckperms"), complete("catalog on survival history --plugin "));

        List<String> commands = complete("catalog on survival ");
        assertTrue(commands.containsAll(List.of("list", "info", "history", "trash", "settings", "install")),
                commands.toString());
        assertFalse(commands.contains("on") || commands.contains("reload"), commands.toString());
        assertEquals(List.of("all", "LuckPerms"), complete("catalog on survival update "));
        assertEquals(List.of("WorldEdit"), complete("catalog on survival track W"));
        assertTrue(complete("catalog on survival trash restore ").contains("Vault"));
    }

    @Test
    @DisplayName("Brigadier only knows the commands another server takes")
    void brigadier() throws CommandSyntaxException {

        assertEquals(List.of("and", "auto", "cancel", "channel", "history", "hold", "info", "install", "list", "search",
                "settings", "soak", "track", "trash", "unhold", "uninstall", "untrack", "update", "versions"),
                suggested("catalog on survival "));
        assertEquals(List.of("all", "survival"), suggested("catalog on "));
        assertEquals(List.of("auto", "channel", "history", "hold", "list", "soak", "unhold", "update"),
                suggested("catalog on all "));
        assertEquals(List.of("LuckPerms"), suggested("catalog on all update Lu"));
        assertEquals(List.of("LuckPerms"), suggested("catalog on survival versions Lu"));
        assertEquals(List.of("luckperms"), suggested("catalog on survival history --plugin lu"));
        assertEquals(List.of(), suggested("catalog on nowhere info "));

        rejected("catalog on survival versions");
        rejected("catalog on survival nonsense");
        rejected("catalog on survival reload");
        rejected("catalog on all trash");
        rejected("catalog on survival servers luckperms");
        rejected("catalog on");

        console.lines.clear();
        brigadier.execute("catalog on nowhere list", console);
        assertEquals(List.of("", "nowhere is not on the network"), console.lines);

        console.lines.clear();
        brigadier.execute("catalog on survival settings luckperms", console);
        assertTrue(String.join("\n", console.lines).contains("LuckPerms · survival"));
    }

    @Test
    @DisplayName("without on a command never asks for a server")
    void local() {

        for (ExecutableCommand<CommandActor> command : lamp.registry()) {
            if (!command.path().contains(" on ")) {
                assertFalse(command.parameters().containsKey("server"), command.path());
            }
        }

        for (String line : List.of("list", "info luckperms", "versions luckperms", "settings luckperms", "trash",
                "history", "search luckperms", "list --held", "trash --page 2", "install luckperms",
                "install luckperms 5.5.0 --incompatible", "update all", "cancel luckperms", "uninstall luckperms",
                "untrack luckperms", "track WorldEdit", "trash restore Vault", "trash delete all",
                "auto luckperms on", "soak luckperms 2h", "channel luckperms beta", "hold luckperms",
                "unhold luckperms")) {
            assertTrue(accepted("catalog " + line), line);
            assertTrue(accepted("catalog on survival " + line), line);
        }

        for (String line : List.of("info", "versions", "settings", "list survival", "trash survival",
                "history survival")) {
            assertFalse(accepted("catalog " + line), line);
            assertFalse(accepted("catalog on survival " + line), line);
        }
    }

    /**
     * @return whether Brigadier would run the line
     */
    private boolean accepted(String line) {
        ParseResults<CommandActor> parsed = brigadier.parse(line, console);
        return !parsed.getReader().canRead() && parsed.getContext().getCommand() != null;
    }

    @Test
    @DisplayName("a line Brigadier did not check never falls back to a shorter command")
    void unchecked() {

        for (String line : List.of("catalog on survival versions", "catalog on survival nonsense",
                "catalog on survival uninstall", "catalog on survival reload", "catalog nonsense")) {
            String shown = run(line);
            assertFalse(shown.contains("Vulpine") || shown.contains("Catalog ·"), line + "\n" + shown);
            assertFalse(shown.isBlank(), line);
        }
    }

}
