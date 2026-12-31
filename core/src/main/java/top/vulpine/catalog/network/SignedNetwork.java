package top.vulpine.catalog.network;

import top.vulpine.catalog.CatalogAction;
import top.vulpine.commons.log.Logger;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * A {@link Network} whose inventories and messages are signed with a secret every server shares.
 *
 * <p>What is stored starts with its signature on its own line. The signature is an HMAC-SHA256 of
 * where it is stored and the content. Anything without a valid signature is left out. So is
 * anything stored under another server's name.</p>
 */
public final class SignedNetwork implements Network {

    private static final String ALGORITHM = "HmacSHA256";

    /** Goes before the server's name in the signature of a message. No server name holds a colon. */
    private static final String MAILBOX = "mailbox:";

    private final Network network;

    private final SecretKeySpec key;

    /** The servers already reported for signing with another secret. */
    private final Set<String> warned = ConcurrentHashMap.newKeySet();

    /**
     * @param secret the secret every server on the network shares
     */
    public SignedNetwork(Network network, String secret) {
        this.network = network;
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM);
    }

    @Override
    public CompletionStage<Boolean> claim(String server, Duration ttl) {
        return network.claim(server, ttl);
    }

    @Override
    public CompletionStage<Boolean> renew(String server, Duration ttl) {
        return network.renew(server, ttl);
    }

    @Override
    public CompletionStage<Void> release(String server) {
        return network.release(server);
    }

    @Override
    public CompletionStage<Void> publish(String server, String inventory) {
        return network.publish(server, seal(server, inventory));
    }

    @Override
    public CompletionStage<Map<String, String>> inventories() {

        return network.inventories().thenApply(stored -> {

            Map<String, String> out = new LinkedHashMap<>();

            for (Map.Entry<String, String> entry : stored.entrySet()) {

                String inventory = open(entry.getKey(), entry.getValue());

                if (inventory != null) {
                    out.put(entry.getKey(), inventory);
                    warned.remove(entry.getKey());
                } else if (warned.add(entry.getKey())) {
                    Logger.warn(CatalogAction.NETWORK, "Ignoring " + entry.getKey()
                            + ": it signs with a different network.secret. Copy the secret from one"
                            + " server to all the others.");
                }
            }

            return out;
        });
    }

    @Override
    public CompletionStage<Set<String>> online() {
        return network.online();
    }

    @Override
    public CompletionStage<Void> send(String server, String message) {
        return network.send(server, seal(MAILBOX + server, message));
    }

    @Override
    public CompletionStage<Void> receive(String server, Consumer<String> messages) {

        return network.receive(server, stored -> {

            String message = open(MAILBOX + server, stored);

            if (message == null) {
                Logger.debug(CatalogAction.NETWORK, "Ignored a message with a wrong signature.");
                return;
            }

            messages.accept(message);
        });
    }

    @Override
    public CompletionStage<Void> left(String player, Duration ttl) {
        return network.left(player, ttl);
    }

    @Override
    public CompletionStage<Void> forgetLeft(String player) {
        return network.forgetLeft(player);
    }

    @Override
    public CompletionStage<Boolean> hasLeft(String player) {
        return network.hasLeft(player);
    }

    @Override
    public CompletionStage<Set<String>> tell(String player, Set<String> facts, Duration ttl) {
        return network.tell(player, facts, ttl);
    }

    @Override
    public CompletionStage<Instant> time() {
        return network.time();
    }

    @Override
    public CompletionStage<Duration> ping() {
        return network.ping();
    }

    @Override
    public void close() {
        network.close();
    }

    private String seal(String place, String content) {
        return sign(place, content) + "\n" + content;
    }

    /**
     * The content of a stored value.
     *
     * @param place where it was stored
     * @return the content, or null when the signature does not match
     */
    private String open(String place, String stored) {

        int split = stored.indexOf('\n');

        if (split < 0) {
            return null;
        }

        String content = stored.substring(split + 1);
        byte[] expected = sign(place, content).getBytes(StandardCharsets.UTF_8);
        byte[] given = stored.substring(0, split).getBytes(StandardCharsets.UTF_8);

        return MessageDigest.isEqual(expected, given) ? content : null;
    }

    private String sign(String place, String content) {

        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            mac.update(place.getBytes(StandardCharsets.UTF_8));
            mac.update((byte) '\n');
            byte[] signature = mac.doFinal(content.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(signature);
        } catch (GeneralSecurityException e) {
            // Every JVM ships HmacSHA256.
            throw new IllegalStateException(e);
        }
    }

}
