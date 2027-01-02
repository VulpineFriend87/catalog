package top.vulpine.catalog.network;

import top.vulpine.catalog.json.Json;
import top.vulpine.catalog.network.model.Message;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;

/**
 * A network in memory. A message is read as soon as it is sent.
 */
public final class MemoryNetwork implements Network {

    /** The names that are taken. */
    public final Set<String> names = new HashSet<>();

    /** The inventories as stored by server. */
    public final Map<String, String> inventories = new LinkedHashMap<>();

    /** The messages as stored in the order they were sent. */
    public final List<Sent> sent = new ArrayList<>();

    /** The time on the network. */
    public Instant now = Instant.parse("2026-12-31T10:00:00Z");

    /** How many of the next messages are lost to an error. */
    public int failing;

    /** The players that left a server. */
    public final Set<String> left = new HashSet<>();

    private final Set<String> told = new HashSet<>();

    private final Map<String, Consumer<String>> mailboxes = new HashMap<>();

    /**
     * Puts a message in a mailbox without going through a server.
     */
    public void deliver(String server, String message) {

        Consumer<String> mailbox = mailboxes.get(server);

        if (mailbox != null) {
            mailbox.accept(message);
        }
    }

    /**
     * Makes a server refuse everything it is asked.
     */
    public void refuse(String server, String reason) {
        mailboxes.put(server, json -> {
            Message request = Json.compact().fromJson(json, Message.class);
            deliver(request.from(), Json.compact().toJson(Message.builder().id(request.id())
                    .kind(Message.Kind.FAILED).from(server).sentAt(now).error(reason).build()));
        });
    }

    @Override
    public CompletionStage<Boolean> claim(String server, Duration ttl) {
        return CompletableFuture.completedFuture(names.add(server));
    }

    @Override
    public CompletionStage<Boolean> renew(String server, Duration ttl) {
        return CompletableFuture.completedFuture(names.contains(server));
    }

    @Override
    public CompletionStage<Void> release(String server) {
        names.remove(server);
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletionStage<Void> publish(String server, String inventory) {
        inventories.put(server, inventory);
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletionStage<Map<String, String>> inventories() {
        return CompletableFuture.completedFuture(new LinkedHashMap<>(inventories));
    }

    @Override
    public CompletionStage<Set<String>> online() {
        return CompletableFuture.completedFuture(Set.copyOf(names));
    }

    @Override
    public CompletionStage<Void> send(String server, String message) {

        if (failing > 0) {
            failing--;
            return CompletableFuture.failedFuture(new IllegalStateException("Connection refused"));
        }

        sent.add(new Sent(server, message));
        deliver(server, message);
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletionStage<Void> receive(String server, Consumer<String> messages) {
        mailboxes.put(server, messages);
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletionStage<Void> left(String player, Duration ttl) {
        left.add(player);
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletionStage<Void> forgetLeft(String player) {
        left.remove(player);
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletionStage<Boolean> hasLeft(String player) {
        return CompletableFuture.completedFuture(left.contains(player));
    }

    @Override
    public CompletionStage<Set<String>> tell(String player, Set<String> facts, Duration ttl) {

        Set<String> out = new HashSet<>(facts);
        out.removeIf(fact -> !told.add(player + ":" + fact));
        return CompletableFuture.completedFuture(out);
    }

    @Override
    public CompletionStage<Instant> time() {
        return CompletableFuture.completedFuture(now);
    }

    @Override
    public CompletionStage<Duration> ping() {
        return CompletableFuture.completedFuture(Duration.ZERO);
    }

    @Override
    public void close() {
    }

    /**
     * A message as stored.
     */
    public record Sent(String server, String message) {
    }

}
