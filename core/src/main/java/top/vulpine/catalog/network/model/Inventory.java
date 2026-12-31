package top.vulpine.catalog.network.model;

import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import lombok.Builder;
import lombok.Getter;
import lombok.experimental.Accessors;
import top.vulpine.catalog.json.Json;
import top.vulpine.catalog.server.ServerState;
import top.vulpine.catalog.server.Snapshot;

import java.time.Instant;

/**
 * What one server publishes to the network.
 *
 * <p>Every field but {@code state} keeps its name and type in every protocol.</p>
 */
@Getter
@Builder
@Accessors(fluent = true)
public final class Inventory {

    /**
     * The format of the state and of the {@link top.vulpine.catalog.server.Action}s. Raised when a
     * field of either is removed, renamed or changes meaning.
     */
    public static final int PROTOCOL = 1;

    private String server;

    /** The platform's Modrinth loader id. */
    private String platform;

    /** The Minecraft version, or the proxy's own version on a proxy. */
    private String serverVersion;

    /** The Catalog version the server runs. */
    private String catalog;

    /** The {@link #PROTOCOL} of the Catalog that published it. */
    private int protocol;

    private Instant publishedAt;

    /** A {@link Snapshot} as JSON. */
    private JsonElement state;

    /**
     * @return what the server held, or null when it was published with another protocol
     */
    public ServerState state() {

        if (protocol != PROTOCOL) {
            return null;
        }

        try {
            return Json.compact().fromJson(state, Snapshot.class);
        } catch (JsonParseException e) {
            return null;
        }
    }

    /**
     * Builder methods Lombok does not generate.
     */
    public static final class InventoryBuilder {

        /**
         * Stores the state in the current {@link #PROTOCOL}.
         */
        public InventoryBuilder holding(ServerState server) {
            this.protocol = PROTOCOL;
            this.state = Json.compact().toJsonTree(Snapshot.of(server));
            return this;
        }

    }

}
