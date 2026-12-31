package top.vulpine.catalog.network.model;

import com.google.gson.JsonElement;
import lombok.Builder;
import lombok.Getter;
import lombok.experimental.Accessors;

import java.time.Instant;

/**
 * What one server leaves in the mailbox of another.
 *
 * <p>Every field but {@code action} and {@code result} keeps its name and type in every
 * protocol.</p>
 */
@Getter
@Builder
@Accessors(fluent = true)
public final class Message {

    /** The request it is or answers. */
    private String id;

    private Kind kind;

    /** The server that sent it. */
    private String from;

    /** When it was sent by the clock of the network. */
    private Instant sentAt;

    /** The {@link Inventory#PROTOCOL} of the Catalog that sent it. */
    private int protocol;

    /** The {@link top.vulpine.catalog.server.Action} of a request as JSON. */
    private JsonElement action;

    /** What a finished action returned. */
    private JsonElement result;

    /** Why the action failed. */
    private String error;

    /**
     * A request is answered with {@code RECEIVED} at once. {@code DONE} or {@code FAILED} follows.
     */
    public enum Kind {
        REQUEST,
        RECEIVED,
        DONE,
        FAILED
    }

}
