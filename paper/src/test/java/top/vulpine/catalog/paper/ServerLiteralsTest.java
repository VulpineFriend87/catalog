package top.vulpine.catalog.paper;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.tree.CommandNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import static com.mojang.brigadier.arguments.StringArgumentType.greedyString;
import static com.mojang.brigadier.arguments.StringArgumentType.string;
import static com.mojang.brigadier.builder.LiteralArgumentBuilder.literal;
import static com.mojang.brigadier.builder.RequiredArgumentBuilder.argument;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("ServerLiterals")
class ServerLiteralsTest {

    private CommandDispatcher<Object> client;

    @BeforeEach
    void tree() {
        client = new CommandDispatcher<>();
        for (String root : List.of("catalog", "cata", "catalog:cata", "other")) {
            client.register(literal(root).then(literal("on").then(argument("server", string())
                    .executes(context -> 1)
                    .then(literal("info").then(argument("plugin", string()).executes(context -> 1))))));
        }
    }

    /**
     * @return whether the client shows the line without red
     */
    private boolean accepted(String line) {
        ParseResults<Object> parsed = client.parse(line, new Object());
        return !parsed.getReader().canRead() && parsed.getExceptions().isEmpty()
                && parsed.getContext().getLastChild().getCommand() != null;
    }

    @Test
    @DisplayName("only the servers on the network are accepted")
    void knownServers() {

        ServerLiterals.name(client.getRoot(), List.of("folia", "proxy"), (server, command) -> true);

        for (String root : List.of("catalog", "cata", "catalog:cata")) {
            assertTrue(accepted(root + " on folia"), root);
            assertTrue(accepted(root + " on proxy info luckperms"), root);
            assertFalse(accepted(root + " on nowhere"), root);
            assertFalse(accepted(root + " on nowhere info luckperms"), root);
            assertFalse(accepted(root + " on folia ifno"), root);
        }

        assertEquals(List.of("folia", "proxy"), client.getCompletionSuggestions(
                client.parse("cata on ", new Object())).join().getList().stream().map(one -> one.getText()).toList());
    }

    @Test
    @DisplayName("each server only takes the commands the player may run there")
    void permissions() {

        ServerLiterals.name(client.getRoot(), List.of("folia", "proxy", "hub"),
                (server, command) -> server.equals("folia") || server.equals("proxy") && command.equals("info"));

        assertTrue(accepted("cata on folia"));
        assertTrue(accepted("cata on proxy info luckperms"));
        assertFalse(accepted("cata on proxy"));
        assertFalse(accepted("cata on hub info luckperms"));
    }

    @Test
    @DisplayName("another plugin's command is left alone")
    void otherCommands() {
        ServerLiterals.name(client.getRoot(), List.of("folia"), (server, command) -> true);
        assertTrue(accepted("other on nowhere"));
    }

    @Test
    @DisplayName("the argument stays while no server is known")
    void noServers() {
        ServerLiterals.name(client.getRoot(), List.of(), (server, command) -> true);
        assertTrue(accepted("cata on nowhere"));
    }

    @Test
    @DisplayName("all keeps its own commands")
    void everyServer() {

        client.register(literal("catalog").then(literal("on").then(literal("all").executes(context -> 1)
                .then(literal("update").then(argument("plugin", string()).executes(context -> 1)))
                .then(literal("history").executes(context -> 1)))));

        ServerLiterals.name(client.getRoot(), List.of("folia"),
                (server, command) -> server.equals("folia") || !command.equals("update"));

        assertTrue(accepted("cata on all"));
        assertTrue(accepted("cata on all history"));
        assertFalse(accepted("cata on all update luckperms"));
        assertFalse(accepted("cata on all info luckperms"));
        assertTrue(accepted("cata on folia info luckperms"));
    }

    /**
     * Gives the command what several servers take.
     */
    private void several() {
        client.register(literal("catalog").then(literal("on")
                .then(literal("all").executes(context -> 1)
                        .then(literal("list").executes(context -> 1))
                        .then(literal("update").then(argument("plugin", string()).executes(context -> 1))))
                .then(argument("server", string())
                        .then(literal("list").executes(context -> 1))
                        .then(literal("update").then(argument("plugin", string()).executes(context -> 1)))
                        .then(literal("and").then(argument("servers", greedyString()).executes(context -> 1))))));
    }

    private List<String> suggested(String line) {
        return client.getCompletionSuggestions(client.parse(line, new Object())).join().getList().stream()
                .map(Suggestion::getText).toList();
    }

    @Test
    @DisplayName("servers already named are left out in any order")
    void severalServers() {

        several();
        ServerLiterals.name(client.getRoot(), List.of("folia", "hub", "proxy"), (server, command) -> true);

        assertEquals(List.of("and", "info", "list", "update"), suggested("cata on folia "));
        assertEquals(List.of("hub", "proxy"), suggested("cata on folia and "));
        assertEquals(List.of("and", "list", "update"), suggested("cata on folia and hub "));
        assertEquals(List.of("proxy"), suggested("cata on folia and hub and "));
        assertEquals(List.of("folia"), suggested("cata on hub and proxy and "));
        assertEquals(List.of("list", "update"), suggested("cata on hub and proxy and folia "));

        assertTrue(accepted("cata on folia and hub"));
        assertTrue(accepted("cata on proxy and hub and folia update luckperms"));

        for (String line : List.of("folia and", "folia and folia", "folia and all list", "folia and nowhere list",
                "folia and hub info luckperms", "folia and hub and folia list", "all and hub list")) {
            assertFalse(accepted("cata on " + line), line);
        }
    }

    @Test
    @DisplayName("several servers only take what the player may run on each")
    void severalPermissions() {

        several();
        ServerLiterals.name(client.getRoot(), List.of("folia", "hub", "proxy"), (server, command) ->
                !server.equals("proxy") && !(server.equals("hub") && command.equals("list")));

        assertEquals(List.of("hub"), suggested("cata on folia and "));
        assertEquals(List.of("update"), suggested("cata on folia and hub "));
        assertFalse(accepted("cata on folia and hub"));
        assertTrue(accepted("cata on hub and folia update luckperms"));
    }

    @Test
    @DisplayName("a large network keeps the tree small and takes any number of servers")
    void largeNetworks() {

        assertEquals(8, ServerWords.remembered(8));
        assertEquals(1, ServerWords.remembered(32));
        assertEquals(0, ServerWords.remembered(33));

        for (int size : List.of(8, 9, 12, 32, 33, 200)) {

            tree();
            several();

            List<String> servers = IntStream.range(0, size).mapToObj(number -> "s" + number).toList();
            ServerLiterals.name(client.getRoot(), servers, (server, command) -> true);

            Set<CommandNode<Object>> nodes = Collections.newSetFromMap(new IdentityHashMap<>());
            collect(client.getRoot(), nodes);
            assertTrue(nodes.size() < 2000, size + " servers: " + nodes.size());

            assertTrue(accepted("cata on " + String.join(" and ", servers) + " update luckperms"), size + " servers");
            assertFalse(accepted("cata on s0 and s1 info luckperms"), size + " servers");
            assertEquals(size > 32, suggested("cata on s0 and ").contains("s0"), size + " servers");
        }
    }

    /**
     * Everything Minecraft numbers to send the tree.
     */
    private static void collect(CommandNode<Object> node, Set<CommandNode<Object>> nodes) {
        if (nodes.add(node)) {
            node.getChildren().forEach(child -> collect(child, nodes));
            if (node.getRedirect() != null) {
                collect(node.getRedirect(), nodes);
            }
        }
    }

}
