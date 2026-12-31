package top.vulpine.catalog.network;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import redis.clients.jedis.DefaultJedisClientConfig;
import redis.clients.jedis.HostAndPort;
import redis.clients.jedis.RedisClient;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Exercises {@link RedisNetwork} against a real Redis.
 *
 * <p>Excluded from the normal build. Run it with {@code gradlew :core:integrationTest} and
 * {@code CATALOG_REDIS} set to {@code host:port}. {@code CATALOG_REDIS_PASSWORD} is optional.</p>
 */
@Tag("integration")
class RedisNetworkIntegrationTest {

    /** A name no real server uses. */
    private static final String SERVER = "catalog-test-" + ProcessHandle.current().pid();

    /** A network no real server is on. */
    private static final String ID = "test";

    private static final String OTHER = "other-test";

    private static RedisNetwork network;

    private static String address;

    private static String password;

    @BeforeAll
    static void connect() {

        address = System.getenv("CATALOG_REDIS");
        assumeTrue(address != null && !address.isEmpty(), "CATALOG_REDIS is not set");

        String given = System.getenv("CATALOG_REDIS_PASSWORD");
        password = given == null ? "" : given;
        network = RedisNetwork.connect(address(), ID, Duration.ofMinutes(1));
    }

    @AfterAll
    static void close() {

        if (network == null) {
            return;
        }

        network.close();

        // Leaves nothing behind on a Redis that real servers use.
        DefaultJedisClientConfig.Builder config = DefaultJedisClientConfig.builder();

        if (!password.isEmpty()) {
            config.password(password);
        }

        try (RedisClient redis = RedisClient.builder()
                .hostAndPort(new HostAndPort(address().host(), address().port()))
                .clientConfig(config.build())
                .build()) {
            for (String id : List.of(ID, OTHER)) {

                String prefix = "catalog:" + id + ":";

                redis.del(prefix + "alive:" + SERVER, prefix + "server:" + SERVER, prefix + "mailbox:" + SERVER,
                        prefix + "left:" + SERVER, prefix + "told:" + SERVER + ":a",
                        prefix + "told:" + SERVER + ":b");
                redis.srem(prefix + "servers", SERVER);
            }
        }
    }

    /**
     * {@code CATALOG_REDIS} as {@code host:port}.
     */
    private static RedisNetwork.Address address() {

        int colon = address.lastIndexOf(':');
        return new RedisNetwork.Address(address.substring(0, colon),
                Integer.parseInt(address.substring(colon + 1)), "", password, 0, false);
    }

    @Test
    @DisplayName("a player that left is remembered for a while")
    void left() throws InterruptedException {

        assertFalse(network.hasLeft(SERVER).toCompletableFuture().join());

        network.left(SERVER, Duration.ofSeconds(1)).toCompletableFuture().join();
        assertTrue(network.hasLeft(SERVER).toCompletableFuture().join());
        Thread.sleep(1500);
        assertFalse(network.hasLeft(SERVER).toCompletableFuture().join());

        network.left(SERVER, Duration.ofSeconds(30)).toCompletableFuture().join();
        network.forgetLeft(SERVER).toCompletableFuture().join();
        assertFalse(network.hasLeft(SERVER).toCompletableFuture().join());
    }

    @Test
    @DisplayName("a player is told a fact once")
    void tell() {
        assertEquals(Set.of("a"), network.tell(SERVER, Set.of("a"), Duration.ofSeconds(30))
                .toCompletableFuture().join());
        assertEquals(Set.of("b"), network.tell(SERVER, Set.of("a", "b"), Duration.ofSeconds(30))
                .toCompletableFuture().join());
    }

    @Test
    @DisplayName("a mailbox gives each message once in order and only the new ones")
    void mailbox() throws InterruptedException {

        network.send(SERVER, "before").toCompletableFuture().join();

        BlockingQueue<String> read = new LinkedBlockingQueue<>();
        network.receive(SERVER, read::add).toCompletableFuture().join();

        network.send(SERVER, "one").toCompletableFuture().join();
        network.send(SERVER, "two").toCompletableFuture().join();
        assertEquals("one", read.poll(5, TimeUnit.SECONDS));
        assertEquals("two", read.poll(5, TimeUnit.SECONDS));

        // Longer than one read waits.
        assertNull(read.poll(12, TimeUnit.SECONDS));

        network.send(SERVER, "three").toCompletableFuture().join();
        assertEquals("three", read.poll(2, TimeUnit.SECONDS));
    }

    @Test
    @DisplayName("two networks on one Redis have the same names without seeing each other")
    void networks() {

        String name = SERVER + "-2";
        RedisNetwork other = RedisNetwork.connect(address(), OTHER, Duration.ofSeconds(1));
        RedisNetwork here = RedisNetwork.connect(address(), ID, Duration.ofSeconds(1));

        try {

            assertTrue(here.claim(name, Duration.ofSeconds(5)).toCompletableFuture().join());
            assertTrue(other.claim(name, Duration.ofSeconds(5)).toCompletableFuture().join());

            other.publish(SERVER, "{}").toCompletableFuture().join();

            assertEquals(Set.of(SERVER), other.inventories().toCompletableFuture().join().keySet());
            assertFalse(here.online().toCompletableFuture().join().contains(name));

        } finally {
            here.close();
            other.close();
        }
    }

    @Test
    @DisplayName("every server reads the same clock")
    void time() {

        Instant first = network.time().toCompletableFuture().join();
        Instant second = network.time().toCompletableFuture().join();

        assertFalse(second.isBefore(first));
        assertTrue(Duration.between(first, second).compareTo(Duration.ofSeconds(5)) < 0);
        assertTrue(Duration.between(first, Instant.now()).abs().compareTo(Duration.ofDays(1)) < 0);
    }

    @Test
    @DisplayName("a name is taken once, renewed, listed and given back")
    void names() {

        assertTrue(network.claim(SERVER, Duration.ofSeconds(30)).toCompletableFuture().join());
        assertFalse(network.claim(SERVER, Duration.ofSeconds(30)).toCompletableFuture().join());
        assertTrue(network.renew(SERVER, Duration.ofSeconds(30)).toCompletableFuture().join());

        network.publish(SERVER, "{}").toCompletableFuture().join();

        assertTrue(network.online().toCompletableFuture().join().contains(SERVER));
        assertEquals("{}", network.inventories().toCompletableFuture().join().get(SERVER));

        network.release(SERVER).toCompletableFuture().join();

        assertFalse(network.online().toCompletableFuture().join().contains(SERVER));
        assertFalse(network.renew(SERVER, Duration.ofSeconds(30)).toCompletableFuture().join());
    }

}
