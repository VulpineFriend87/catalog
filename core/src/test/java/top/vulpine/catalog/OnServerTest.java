package top.vulpine.catalog;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.logger.slf4j.ComponentLogger;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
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
import top.vulpine.catalog.command.argument.Callers;
import top.vulpine.catalog.command.navigation.ClickContext;
import top.vulpine.catalog.config.Config;
import top.vulpine.catalog.network.Network;
import top.vulpine.catalog.platform.FakePlatform;
import top.vulpine.catalog.platform.Viewer;
import top.vulpine.commons.log.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code /catalog on} against a network in memory.
 */
@DisplayName("/catalog on")
class OnServerTest {

    private final Store network = new Store();

    private final Console console = new Console();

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

        network.online.add("survival");

        // Never started. Only the network is there.
        catalog = new Catalog(new FakePlatform(Path.of("")), Config::new);
        catalog.join(network, "lobby");

        lamp = Lamp.<CommandActor>builder()
                .accept(new Callers<>(actor -> console))
                .dependency(Catalog.class, catalog)
                .build();

        ClickContext clicks = new ClickContext();
        lamp.register(new Commands(catalog, clicks).registries().toArray());
        clicks.dispatcher((actor, line) -> lamp.dispatch(actor, line));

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
        console.lines.clear();
        lamp.dispatch(console, line);
        return String.join("\n", console.lines);
    }

    private List<String> complete(String line) {
        return lamp.autoCompleter().complete(console, line);
    }

    @Test
    @DisplayName("shows another server's plugins without the actions")
    void list() {

        String shown = run("catalog on survival list");

        assertTrue(shown.contains("Catalog · survival"), shown);
        assertTrue(shown.contains("LuckPerms"), shown);
        assertTrue(shown.contains("WorldEdit"), shown);
        assertTrue(shown.contains("/catalog on survival history"), shown);
        assertTrue(shown.contains("[/catalog network]"), shown);
        assertFalse(shown.contains("update all"), shown);
        assertFalse(shown.contains("uninstall"), shown);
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
        assertFalse(trash.contains("restore") || trash.contains("delete"), trash);

        String settings = run("catalog on survival settings luckperms");
        assertTrue(settings.contains("LuckPerms · survival") && settings.contains("Soak"), settings);
        assertFalse(settings.contains("jar is not removed"), settings);
        assertTrue(settings.contains("/catalog on survival info luckperms"), settings);
    }

    @Test
    @DisplayName("every button on another server's screen stays on that server")
    void buttons() {

        console.player = true;

        for (String line : List.of("list", "list --held", "history", "trash", "settings luckperms")) {

            console.clicks.clear();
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

        assertEquals(List.of("proxy", "survival"), complete("catalog on "));
        assertEquals("\nNo permission on proxy", run("catalog on proxy list"));
        assertTrue(permitted("catalog on proxy trash"));
        assertEquals("\nNo permission on proxy", run("catalog on proxy info luckperms"));

        // Nothing leaks through completion.
        assertEquals(List.of(), complete("catalog on proxy info "));
        assertEquals(List.of(), suggested("catalog on proxy info "));
        assertEquals(List.of("LuckPerms"), complete("catalog on survival info Lu"));

        console.nodes = List.of("on.survival");
        assertEquals(List.of("survival"), complete("catalog on "));
        assertEquals(List.of("survival"), suggested("catalog on "));
        assertEquals(List.of("on"), complete("catalog o"));

        console.nodes = List.of("command.info");
        assertEquals(List.of(), complete("catalog o"));
        assertEquals(List.of(), suggested("catalog on "));
    }

    @Test
    @DisplayName("an offline server is shown as it was")
    void offline() {

        network.online.clear();
        String shown = run("catalog on survival list");

        assertTrue(shown.contains("Offline. Last seen"), shown);
        assertTrue(shown.contains("LuckPerms"), shown);
    }

    @Test
    @DisplayName("refuses actions, unknown servers and other protocols")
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
        assertTrue(commands.containsAll(List.of("list", "info", "history", "trash", "settings")),
                commands.toString());
        assertFalse(commands.contains("install") || commands.contains("on"), commands.toString());
        assertFalse(complete("catalog on survival trash ").contains("restore"));
    }

    @Test
    @DisplayName("Brigadier only knows the commands another server takes")
    void brigadier() throws CommandSyntaxException {

        assertEquals(List.of("history", "info", "list", "search", "settings", "trash", "versions"),
                suggested("catalog on survival "));
        assertEquals(List.of("survival"), suggested("catalog on "));
        assertEquals(List.of("LuckPerms"), suggested("catalog on survival versions Lu"));
        assertEquals(List.of("luckperms"), suggested("catalog on survival history --plugin lu"));
        assertEquals(List.of(), suggested("catalog on nowhere info "));

        rejected("catalog on survival versions");
        rejected("catalog on survival nonsense");
        rejected("catalog on survival uninstall luckperms");
        rejected("catalog on survival trash restore Vault");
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
                "history", "search luckperms", "list --held", "trash --page 2")) {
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
                "catalog on survival uninstall luckperms", "catalog nonsense")) {
            String shown = run(line);
            assertFalse(shown.contains("Vulpine") || shown.contains("Catalog ·"), line + "\n" + shown);
            assertFalse(shown.isBlank(), line);
        }
    }

    /**
     * The console as Lamp and Catalog see it.
     */
    private final class Console implements CommandActor, Viewer {

        private final List<String> lines = new ArrayList<>();

        /** The commands behind the buttons it was sent. */
        private final List<String> clicks = new ArrayList<>();

        /** Players get buttons. The console gets their commands as text. */
        private boolean player;

        /** The permissions it holds. */
        private List<String> nodes = List.of("command", "on");

        @Override
        public @NotNull String name() {
            return "CONSOLE";
        }

        @Override
        public @NotNull UUID uniqueId() {
            return new UUID(0, 0);
        }

        @Override
        public void sendRawMessage(@NotNull String message) {
            lines.add(message);
        }

        @Override
        public void sendRawError(@NotNull String message) {
            lines.add(message);
        }

        @Override
        public Lamp<?> lamp() {
            return lamp;
        }

        @Override
        public boolean isPlayer() {
            return player;
        }

        @Override
        public void send(Component line) {
            lines.add(PlainTextComponentSerializer.plainText().serialize(line));
            collect(line);
        }

        private void collect(Component component) {

            if (component.clickEvent() != null) {
                clicks.add(component.clickEvent().value());
            }

            component.children().forEach(this::collect);
        }

        @Override
        public boolean has(String node) {
            return nodes.stream().anyMatch(held -> node.equals(held) || node.startsWith(held + "."));
        }

        @Override
        public boolean hasAny(String node) {
            return has(node) || nodes.stream().anyMatch(held -> held.startsWith(node + "."));
        }

    }

    /**
     * A network in memory that never gives this server its name.
     */
    private static final class Store implements Network {

        private final Map<String, String> inventories = new LinkedHashMap<>();

        private final Set<String> online = new HashSet<>();

        @Override
        public CompletionStage<Boolean> claim(String server, Duration ttl) {
            return new CompletableFuture<>();
        }

        @Override
        public CompletionStage<Boolean> renew(String server, Duration ttl) {
            return CompletableFuture.completedFuture(true);
        }

        @Override
        public CompletionStage<Void> release(String server) {
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletionStage<Void> publish(String server, String inventory) {
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletionStage<Map<String, String>> inventories() {
            return CompletableFuture.completedFuture(inventories);
        }

        @Override
        public CompletionStage<Set<String>> online() {
            return CompletableFuture.completedFuture(online);
        }

        @Override
        public CompletionStage<Duration> ping() {
            return CompletableFuture.completedFuture(Duration.ZERO);
        }

        @Override
        public void close() {
        }

    }

}
