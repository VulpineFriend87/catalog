package top.vulpine.catalog.network;

import net.kyori.adventure.text.logger.slf4j.ComponentLogger;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import top.vulpine.commons.log.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Inventories and messages that only servers with the shared secret can write.
 */
class SignedNetworkTest {

    private static final String SECRET = "a-secret-every-server-shares";

    private final MemoryNetwork store = new MemoryNetwork();

    private final SignedNetwork network = new SignedNetwork(store, SECRET);

    @BeforeAll
    static void logger() {
        Logger.builder().logger(ComponentLogger.logger("Catalog")).build();
    }

    private Map<String, String> read() {
        return network.inventories().toCompletableFuture().join();
    }

    @Test
    @DisplayName("an inventory signed with the secret is read back as it was")
    void signed() {

        network.publish("lobby", "{\"plugins\":[]}").toCompletableFuture().join();

        assertEquals("{\"plugins\":[]}", read().get("lobby"));
        assertTrue(store.inventories.get("lobby").endsWith("\n{\"plugins\":[]}"));
    }

    @Test
    @DisplayName("an inventory changed after signing is left out")
    void tampered() {

        network.publish("lobby", "{\"plugins\":[]}").toCompletableFuture().join();
        store.inventories.computeIfPresent("lobby", (name, value) -> value.replace("[]", "[{\"name\":\"x\"}]"));

        assertFalse(read().containsKey("lobby"));
    }

    @Test
    @DisplayName("an inventory moved under another server's name is left out")
    void moved() {

        network.publish("lobby", "{}").toCompletableFuture().join();
        store.inventories.put("survival", store.inventories.get("lobby"));

        assertFalse(read().containsKey("survival"));
        assertTrue(read().containsKey("lobby"));
    }

    @Test
    @DisplayName("an inventory signed with another secret or not signed at all is left out")
    void foreign() {

        new SignedNetwork(store, "a-different-secret-entirely").publish("lobby", "{}")
                .toCompletableFuture().join();
        store.inventories.put("survival", "{}");

        assertTrue(read().isEmpty());
    }

    @Test
    @DisplayName("a network is known by its secret without giving it away")
    void id() {

        String id = SignedNetwork.id(SECRET);

        assertEquals(id, SignedNetwork.id(SECRET));
        assertNotEquals(id, SignedNetwork.id("a-different-secret-entirely"));
        assertTrue(id.matches("[0-9a-f]{16}"));
    }

    @Test
    @DisplayName("only a message signed for the mailbox it is in is read")
    void messages() {

        List<String> read = new ArrayList<>();
        network.receive("survival", read::add);

        network.send("survival", "{}");
        assertEquals(List.of("{}"), read);

        network.send("lobby", "{\"id\":1}");
        new SignedNetwork(store, "a-different-secret-entirely").send("survival", "{\"id\":2}");
        network.publish("survival", "{\"id\":3}");
        network.send("lobby", "{\"id\":4}");

        // Written by someone without the secret.
        store.deliver("survival", "{\"id\":5}");
        store.deliver("survival", store.sent.get(0).message().replace("{}", "{\"id\":6}"));

        // Moved here from another mailbox and from the inventories.
        store.deliver("survival", store.sent.get(1).message());
        store.deliver("survival", store.inventories.get("survival"));

        assertEquals(List.of("{}"), read);
    }

}
