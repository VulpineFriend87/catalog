package top.vulpine.catalog.network;

import redis.clients.jedis.DefaultJedisClientConfig;
import redis.clients.jedis.HostAndPort;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisClientConfig;
import redis.clients.jedis.Protocol;
import redis.clients.jedis.RedisClient;
import redis.clients.jedis.StreamEntryID;
import redis.clients.jedis.params.SetParams;
import redis.clients.jedis.params.XAddParams;
import redis.clients.jedis.params.XReadParams;
import redis.clients.jedis.resps.StreamEntry;
import redis.clients.jedis.util.SafeEncoder;
import top.vulpine.catalog.CatalogAction;
import top.vulpine.catalog.Errors;
import top.vulpine.commons.log.Logger;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The {@link Network} on a Redis server.
 *
 * <p>Every key starts with {@code catalog:<id>:}. Networks with different ids share a Redis server
 * without seeing each other. {@code servers} is the set of every name that published.
 * {@code server:<name>} holds an inventory for {@link #keep} after its server's last renewal.
 * {@code alive:<name>} expires unless its server renews it. {@code mailbox:<name>} is a stream of the
 * messages for a server. {@code left:<player>} and {@code told:<player>:<fact>} expire on their own.</p>
 */
public final class RedisNetwork implements Network {

    /** The field of a stream entry that holds the message. */
    private static final String MESSAGE = "message";

    /** How long a mailbox outlives its last message. */
    private static final Duration UNREAD = Duration.ofMinutes(1);

    /** How many messages a mailbox holds at most. */
    private static final int CAPACITY = 1000;

    /** How long one read of a mailbox waits for a message. */
    private static final Duration WAIT = Duration.ofSeconds(10);

    /** How long to wait before reading a mailbox again after an error. */
    private static final Duration RETRY = Duration.ofSeconds(5);

    private final RedisClient redis;

    /** What every key starts with. */
    private final String prefix;

    /** Opens the connection a mailbox is read on. */
    private final Supplier<Jedis> connection;

    /** The connection a mailbox is read on, or null for none. */
    private volatile Jedis reading;

    private volatile boolean closed;

    /** How long an inventory outlives its server's last renewal. */
    private final Duration keep;

    private final ExecutorService executor = Executors.newFixedThreadPool(2, task -> {
        Thread thread = new Thread(task, "Catalog network");
        thread.setDaemon(true);
        return thread;
    });

    private RedisNetwork(RedisClient redis, String id, Supplier<Jedis> connection, Duration keep) {
        this.redis = redis;
        this.prefix = "catalog:" + id + ":";
        this.connection = connection;
        this.keep = keep;
    }

    /**
     * Connects to Redis.
     *
     * <p>Blocks, so it must be called off the main thread.</p>
     *
     * @param id   the network to join
     * @param keep how long an offline server stays listed
     */
    public static RedisNetwork connect(Address address, String id, Duration keep) {

        DefaultJedisClientConfig.Builder config = DefaultJedisClientConfig.builder()
                .database(address.database())
                .ssl(address.tls())
                .autoNegotiateProtocol(false)
                .blockingSocketTimeoutMillis((int) WAIT.multipliedBy(2).toMillis());

        if (!address.username().isEmpty()) {
            config.user(address.username());
        }

        if (!address.password().isEmpty()) {
            config.password(address.password());
        }

        HostAndPort host = new HostAndPort(address.host(), address.port());
        JedisClientConfig login = config.build();

        RedisClient redis = RedisClient.builder()
                .hostAndPort(host)
                .clientConfig(login)
                .build();

        try {
            redis.ping();
        } catch (RuntimeException e) {
            redis.close();
            throw e;
        }

        return new RedisNetwork(redis, id, () -> new Jedis(host, login), keep);
    }

    @Override
    public CompletionStage<Boolean> claim(String server, Duration ttl) {
        return run(() -> "OK".equals(redis.set(alive(server), "1",
                SetParams.setParams().nx().ex(ttl.toSeconds()))));
    }

    @Override
    public CompletionStage<Boolean> renew(String server, Duration ttl) {

        return run(() -> {

            boolean kept = redis.expire(alive(server), ttl.toSeconds()) == 1;

            if (kept) {
                redis.expire(inventory(server), kept(ttl));
            }

            return kept;
        });
    }

    @Override
    public CompletionStage<Void> release(String server) {

        return run(() -> {
            redis.del(alive(server));
            return null;
        });
    }

    @Override
    public CompletionStage<Void> publish(String server, String inventory) {

        return run(() -> {
            redis.set(inventory(server), inventory, SetParams.setParams().ex(kept(Presence.TTL)));
            redis.sadd(servers(), server);
            return null;
        });
    }

    @Override
    public CompletionStage<Map<String, String>> inventories() {

        return run(() -> {

            List<String> names = new ArrayList<>(redis.smembers(servers()));
            Map<String, String> out = new LinkedHashMap<>();

            if (names.isEmpty()) {
                return out;
            }

            List<String> values = redis.mget(names.stream()
                    .map(this::inventory)
                    .toArray(String[]::new));

            for (int i = 0; i < names.size(); i++) {

                if (values.get(i) != null) {
                    out.put(names.get(i), values.get(i));
                    continue;
                }

                // Offline longer than it is kept.
                redis.srem(servers(), names.get(i));
            }

            return out;
        });
    }

    @Override
    public CompletionStage<Set<String>> online() {

        return run(() -> {

            List<String> names = new ArrayList<>(redis.smembers(servers()));
            Set<String> out = new HashSet<>();

            if (names.isEmpty()) {
                return out;
            }

            List<String> values = redis.mget(names.stream()
                    .map(this::alive)
                    .toArray(String[]::new));

            for (int i = 0; i < names.size(); i++) {
                if (values.get(i) != null) {
                    out.add(names.get(i));
                }
            }

            return out;
        });
    }

    @Override
    public CompletionStage<Void> send(String server, String message) {

        return run(() -> {
            redis.xadd(mailbox(server), XAddParams.xAddParams().maxLen(CAPACITY), Map.of(MESSAGE, message));
            redis.expire(mailbox(server), UNREAD.toSeconds());
            return null;
        });
    }

    @Override
    public CompletionStage<Void> receive(String server, Consumer<String> messages) {

        return run(() -> {

            List<StreamEntry> newest = redis.xrevrange(mailbox(server), "+", "-", 1);
            StreamEntryID last = newest.isEmpty() ? new StreamEntryID(0, 0) : newest.get(0).getID();

            Thread reader = new Thread(() -> read(mailbox(server), last, messages), "Catalog mailbox");
            reader.setDaemon(true);
            reader.start();
            return null;
        });
    }

    /**
     * Reads a mailbox until the network is closed. A lost connection is opened again.
     *
     * @param last the entry to start after
     */
    private void read(String mailbox, StreamEntryID last, Consumer<String> messages) {

        while (!closed) {

            try (Jedis jedis = connection.get()) {

                reading = jedis;

                while (!closed) {

                    var streams = jedis.xread(XReadParams.xReadParams().block((int) WAIT.toMillis()),
                            Map.of(mailbox, last));

                    // Nothing arrived within the wait.
                    if (streams == null || streams.isEmpty()) {
                        continue;
                    }

                    for (StreamEntry entry : streams.get(0).getValue()) {

                        last = entry.getID();
                        String message = entry.getFields().get(MESSAGE);

                        if (message != null) {
                            messages.accept(message);
                        }
                    }
                }

            } catch (RuntimeException e) {

                if (closed) {
                    return;
                }

                Logger.debug(CatalogAction.NETWORK, "Reading the mailbox again after: " + Errors.rootMessage(e));
                pause();
            }
        }
    }

    private static void pause() {

        try {
            Thread.sleep(RETRY.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public CompletionStage<Void> left(String player, Duration ttl) {

        return run(() -> {
            redis.set(left(player), "1", SetParams.setParams().ex(ttl.toSeconds()));
            return null;
        });
    }

    @Override
    public CompletionStage<Void> forgetLeft(String player) {

        return run(() -> {
            redis.del(left(player));
            return null;
        });
    }

    @Override
    public CompletionStage<Boolean> hasLeft(String player) {
        return run(() -> redis.exists(left(player)));
    }

    @Override
    public CompletionStage<Set<String>> tell(String player, Set<String> facts, Duration ttl) {

        return run(() -> {

            Set<String> out = new HashSet<>();

            for (String fact : facts) {
                if ("OK".equals(redis.set(told(player, fact), "1",
                        SetParams.setParams().nx().ex(ttl.toSeconds())))) {
                    out.add(fact);
                }
            }

            return out;
        });
    }

    @Override
    public CompletionStage<Instant> time() {

        return run(() -> {

            // Seconds and microseconds.
            List<?> now = (List<?>) redis.sendCommand(Protocol.Command.TIME);

            return Instant.ofEpochSecond(Long.parseLong(SafeEncoder.encode((byte[]) now.get(0))),
                    Long.parseLong(SafeEncoder.encode((byte[]) now.get(1))) * 1000);
        });
    }

    @Override
    public CompletionStage<Duration> ping() {

        return run(() -> {
            long start = System.nanoTime();
            redis.ping();
            return Duration.ofNanos(System.nanoTime() - start);
        });
    }

    @Override
    public void close() {
        closed = true;
        executor.shutdown();
        redis.close();

        Jedis open = reading;

        // Ends the read that is waiting for a message.
        if (open != null) {
            open.disconnect();
        }
    }

    /**
     * Seconds an inventory is kept. Never less than the name it belongs to.
     */
    private long kept(Duration ttl) {
        return Math.max(keep.toSeconds(), ttl.toSeconds());
    }

    private <T> CompletionStage<T> run(Supplier<T> call) {
        return CompletableFuture.supplyAsync(call, executor);
    }

    /**
     * Where a Redis server is and how to log in to it.
     *
     * @param username the ACL user, or empty for the default one
     * @param password the password, or empty for none
     */
    public record Address(String host, int port, String username, String password, int database,
                          boolean tls) {
    }

    private String servers() {
        return prefix + "servers";
    }

    private String alive(String server) {
        return prefix + "alive:" + server;
    }

    private String inventory(String server) {
        return prefix + "server:" + server;
    }

    private String left(String player) {
        return prefix + "left:" + player;
    }

    private String told(String player, String fact) {
        return prefix + "told:" + player + ":" + fact;
    }

    private String mailbox(String server) {
        return prefix + "mailbox:" + server;
    }

}
