package top.vulpine.catalog.network;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;

/**
 * Where Catalog servers announce themselves, publish what they hold and leave each other messages.
 */
public interface Network extends AutoCloseable {

    /**
     * Takes a server name for {@code ttl} unless another server holds it.
     *
     * @return true when the name was free
     */
    CompletionStage<Boolean> claim(String server, Duration ttl);

    /**
     * Extends a name this server holds.
     *
     * @return false when the name is no longer held. Redis restarting empty does that.
     */
    CompletionStage<Boolean> renew(String server, Duration ttl);

    /**
     * Gives a name back.
     */
    CompletionStage<Void> release(String server);

    /**
     * Stores what a server holds in place of what it published before.
     *
     * @param inventory the server's inventory as JSON
     */
    CompletionStage<Void> publish(String server, String inventory);

    /**
     * @return every published inventory as JSON by server name
     */
    CompletionStage<Map<String, String>> inventories();

    /**
     * @return the names held right now
     */
    CompletionStage<Set<String>> online();

    /**
     * Leaves a message in a server's mailbox. It expires when it is not read.
     */
    CompletionStage<Void> send(String server, String message);

    /**
     * Reads a server's mailbox from now on.
     *
     * @param messages gets each message once in the order they were sent. It must not block.
     * @return done once the mailbox is being read
     */
    CompletionStage<Void> receive(String server, Consumer<String> messages);

    /**
     * Remembers for {@code ttl} that a player left a server.
     */
    CompletionStage<Void> left(String player, Duration ttl);

    /**
     * Forgets that a player left a server.
     */
    CompletionStage<Void> forgetLeft(String player);

    /**
     * @return whether it is remembered that a player left a server
     */
    CompletionStage<Boolean> hasLeft(String player);

    /**
     * Remembers for {@code ttl} what a player is told.
     *
     * @return the facts the player had not been told
     */
    CompletionStage<Set<String>> tell(String player, Set<String> facts, Duration ttl);

    /**
     * @return the time on the one clock every server reads
     */
    CompletionStage<Instant> time();

    /**
     * @return how long the network took to answer
     */
    CompletionStage<Duration> ping();

    @Override
    void close();

}
