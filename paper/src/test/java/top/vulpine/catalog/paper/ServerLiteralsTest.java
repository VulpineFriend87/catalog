package top.vulpine.catalog.paper;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.mojang.brigadier.arguments.StringArgumentType.string;
import static com.mojang.brigadier.builder.LiteralArgumentBuilder.literal;
import static com.mojang.brigadier.builder.RequiredArgumentBuilder.argument;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("ServerLiterals")
class ServerLiteralsTest {

    private final CommandDispatcher<Object> client = new CommandDispatcher<>();

    @BeforeEach
    void tree() {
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
                && parsed.getContext().getCommand() != null;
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

}
