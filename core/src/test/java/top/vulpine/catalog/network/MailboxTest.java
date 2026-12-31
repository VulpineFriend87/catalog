package top.vulpine.catalog.network;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import net.kyori.adventure.text.logger.slf4j.ComponentLogger;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import top.vulpine.catalog.install.InstallException;
import top.vulpine.catalog.server.Action;
import top.vulpine.commons.log.Logger;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Mailbox")
class MailboxTest {

    private static final Duration SHORT = Duration.ofMillis(100);

    private static final Action EMPTY_TRASH = Action.builder().kind(Action.Kind.EMPTY_TRASH).by("Vulpine").build();

    private final MemoryNetwork network = new MemoryNetwork();

    /** Who asked survival for each action it ran. */
    private final List<String> ran = new ArrayList<>();

    /** Whether survival holds its name. */
    private boolean joined = true;

    private Mailbox lobby;

    @BeforeAll
    static void logger() {
        Logger.builder().logger(ComponentLogger.logger("Catalog")).build();
    }

    @BeforeEach
    void setUp() {
        lobby = open("lobby", Runnable::run, action -> null);
    }

    private Mailbox open(String server, Consumer<Runnable> async, Function<Action, JsonElement> run) {
        Mailbox mailbox = new Mailbox(network, server, () -> joined || server.equals("lobby"), async, run,
                SHORT, SHORT, Duration.ofMillis(1));
        mailbox.open();
        return mailbox;
    }

    private JsonElement run(Action action) {
        ran.add(action.by());
        return new JsonPrimitive(3);
    }

    private String failure(Class<? extends RuntimeException> type) {
        return assertThrows(type, () -> lobby.ask("survival", EMPTY_TRASH)).getMessage();
    }

    @Test
    @DisplayName("an action runs on the other server and its result comes back")
    void answered() {

        open("survival", Runnable::run, this::run);

        assertEquals(3, lobby.ask("survival", EMPTY_TRASH).getAsInt());
        assertEquals(List.of("Vulpine"), ran);
    }

    @Test
    @DisplayName("the reason an action failed comes back")
    void failed() {

        open("survival", Runnable::run, action -> {
            throw new InstallException("The disk is full");
        });

        assertEquals("The disk is full", failure(InstallException.class));
    }

    @Test
    @DisplayName("a result is sent again when Redis was away")
    void sentAgain() {

        open("survival", Runnable::run, action -> {
            network.failing = 3;
            return run(action);
        });

        assertEquals(3, lobby.ask("survival", EMPTY_TRASH).getAsInt());
        assertEquals(0, network.failing);
        assertEquals(1, ran.size());
    }

    @Test
    @DisplayName("says when nothing answers and when the action takes too long")
    void silent() {

        assertEquals("survival did not answer", failure(NetworkException.class));

        // Reads the request. Never gets to the result.
        List<Runnable> waiting = new ArrayList<>();
        open("survival", waiting::add, this::run);
        assertEquals("survival did not answer", failure(NetworkException.class));

        // The answer that comes too late runs nothing.
        network.now = network.now.plus(Mailbox.FRESH).plusMillis(1);
        waiting.get(0).run();
        assertEquals(List.of(), ran);

        open("survival", task -> new Thread(task).start(), action -> {
            try {
                Thread.sleep(SHORT.multipliedBy(3).toMillis());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return null;
        });
        assertEquals("survival has not finished yet", failure(NetworkException.class));
    }

    @Test
    @DisplayName("a request put in the mailbox again is not run again")
    void replayed() {

        open("survival", Runnable::run, this::run);
        lobby.ask("survival", EMPTY_TRASH);
        String request = network.sent.get(0).message();

        network.deliver("survival", request);
        network.now = network.now.plusSeconds(2);
        network.deliver("survival", request);

        // Later than its id is remembered.
        network.now = network.now.plus(Mailbox.FRESH.multipliedBy(3));
        network.deliver("survival", request);

        assertEquals(1, ran.size());
    }

    @Test
    @DisplayName("a restarted server does not run what it ran before")
    void restarted() {

        open("survival", Runnable::run, this::run);
        lobby.ask("survival", EMPTY_TRASH);

        network.now = network.now.plusSeconds(1);
        open("survival", Runnable::run, this::run);
        network.deliver("survival", network.sent.get(0).message());

        assertEquals(1, ran.size());
    }

    @Test
    @DisplayName("a server that lost its name runs nothing")
    void notJoined() {

        open("survival", Runnable::run, this::run);
        joined = false;

        assertEquals("survival did not answer", failure(NetworkException.class));
        assertEquals(List.of(), ran);
    }

    @Test
    @DisplayName("an answer from a server that was not asked is ignored")
    void impostor() {

        // Survival's mailbox passes the request on to someone who answers as creative.
        network.receive("survival", message -> network.deliver("lobby", message
                .replace("REQUEST", "DONE").replace("\"lobby\"", "\"creative\"")));

        assertEquals("survival did not answer", failure(NetworkException.class));
    }

    @Test
    @DisplayName("another protocol is refused and other text is ignored")
    void unreadable() {

        open("survival", Runnable::run, this::run);

        for (String text : List.of("", "null", "[]", "{}", "{\"kind\":\"REQUEST\"}", "nonsense")) {
            network.deliver("survival", text);
        }

        lobby.ask("survival", EMPTY_TRASH);
        String request = network.sent.get(0).message();
        network.sent.clear();
        network.deliver("survival", request.replace("\"protocol\":1", "\"protocol\":2")
                .replaceFirst("\"id\":\"[^\"]*\"", "\"id\":\"other\""));

        assertEquals(1, ran.size());
        assertTrue(network.sent.get(1).message().contains("survival runs a Catalog that is not compatible"));
    }

}
