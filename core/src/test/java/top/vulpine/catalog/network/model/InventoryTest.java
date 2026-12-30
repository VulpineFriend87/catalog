package top.vulpine.catalog.network.model;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import top.vulpine.catalog.json.Json;
import top.vulpine.catalog.modrinth.model.ReleaseChannel;
import top.vulpine.catalog.server.ServerState;
import top.vulpine.catalog.update.model.ServerPlatform;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The format servers with different Catalog versions share.
 *
 * <p>The sample of a protocol is never edited. Raising the protocol adds a new one.</p>
 */
@DisplayName("Inventory")
class InventoryTest {

    private static JsonObject sample() {

        try (InputStream in = InventoryTest.class.getResourceAsStream(
                "/inventory-protocol-" + Inventory.PROTOCOL + ".json")) {
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonObject();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    @DisplayName("reads what a released Catalog published with this protocol")
    void readsSample() {

        ServerState state = Peer.of("survival", true, sample().toString()).state();

        assertEquals(ServerPlatform.PAPER, state.target().platform());
        assertEquals("v5.5.0-bukkit", state.updates().get("Vebnzrzj").to());
        assertEquals("LuckPerms", state.plugin("Vebnzrzj").displayName());
        assertEquals("WorldEdit.jar", state.untracked("1u6JkXh5").fileName());
        assertEquals("Unsupported API version", state.failures().get(0).reason());
        assertEquals("Vulpine", state.history().get(0).by());
        assertEquals("Vault", state.trash().get(0).displayName());
        assertEquals(ReleaseChannel.RELEASE, state.defaultChannel());
    }

    @Test
    @DisplayName("publishes every field an older Catalog with this protocol reads")
    void keepsEveryField() {

        JsonObject sample = sample();
        ServerState state = Peer.of("survival", true, sample.toString()).state();
        Inventory published = Inventory.builder().holding(state).build();

        assertHolds("state", sample.get("state"), Json.compact().toJsonTree(published).getAsJsonObject()
                .get("state"));
    }

    /**
     * Fails when something in {@code expected} is missing or different in {@code actual}.
     */
    private static void assertHolds(String path, JsonElement expected, JsonElement actual) {

        if (expected.isJsonObject()) {
            expected.getAsJsonObject().entrySet().forEach(entry -> {
                String at = path + "." + entry.getKey();
                assertTrue(actual.getAsJsonObject().has(entry.getKey()), at + " is gone");
                assertHolds(at, entry.getValue(), actual.getAsJsonObject().get(entry.getKey()));
            });
            return;
        }

        if (expected.isJsonArray()) {
            for (int i = 0; i < expected.getAsJsonArray().size(); i++) {
                assertHolds(path + "[" + i + "]", expected.getAsJsonArray().get(i),
                        actual.getAsJsonArray().get(i));
            }
            return;
        }

        assertEquals(expected, actual, path);
    }

    @Test
    @DisplayName("a server with another protocol is listed but not opened")
    void otherProtocol() {

        JsonObject newer = sample();
        newer.addProperty("protocol", Inventory.PROTOCOL + 1);
        newer.addProperty("state", "something else");

        Peer peer = Peer.of("survival", true, newer.toString());

        assertNull(peer.state());
        assertEquals("1.0.0", peer.inventory().catalog());
        assertEquals("paper", peer.inventory().platform());
        assertEquals(0, peer.updates());
    }

    @Test
    @DisplayName("a state that is not one is not opened")
    void brokenState() {

        JsonObject broken = sample();
        broken.addProperty("state", "something else");

        assertNull(Peer.of("survival", true, broken.toString()).state());
    }

}
