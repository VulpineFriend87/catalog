package top.vulpine.catalog.network.model;

import top.vulpine.catalog.json.Json;
import top.vulpine.catalog.server.ServerState;

/**
 * A server on the network as this one sees it.
 *
 * @param online    whether it holds its name right now
 * @param inventory what it published last
 * @param state     what it held then, or null when this Catalog cannot read it
 */
public record Peer(String name, boolean online, Inventory inventory, ServerState state) {

    /**
     * @param json the server's inventory as it was published
     */
    public static Peer of(String name, boolean online, String json) {
        Inventory inventory = Json.compact().fromJson(json, Inventory.class);
        return new Peer(name, online, inventory, inventory.state());
    }

    /**
     * @return how many of its plugins have an update on offer
     */
    public int updates() {
        return state == null ? 0 : state.updates().size();
    }

}
