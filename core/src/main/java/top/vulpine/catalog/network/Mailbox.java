package top.vulpine.catalog.network;

import com.google.gson.JsonElement;
import top.vulpine.catalog.CatalogAction;
import top.vulpine.catalog.Errors;
import top.vulpine.catalog.install.InstallException;
import top.vulpine.catalog.json.Json;
import top.vulpine.catalog.network.model.Inventory;
import top.vulpine.catalog.network.model.Message;
import top.vulpine.catalog.server.Action;
import top.vulpine.commons.log.Logger;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Sends actions to other servers and runs the ones they send.
 *
 * <p>A request older than {@link #FRESH} is never run. The sender waits longer than that for
 * {@code RECEIVED}. A request without an answer did nothing.</p>
 */
public final class Mailbox {

    /** How old a request may be when it is read. */
    static final Duration FRESH = Duration.ofSeconds(5);

    /** How long a server has to say it received a request. */
    private static final Duration ANSWER = FRESH.plusSeconds(1);

    /** How long a server has to finish a request it received. */
    private static final Duration FINISH = Duration.ofMinutes(2);

    /** How long to wait before sending a result again. */
    private static final Duration AGAIN = Duration.ofSeconds(2);

    /** How many times a result is sent before giving up. */
    private static final int ATTEMPTS = 10;

    private final Network network;

    private final String server;

    private final BooleanSupplier joined;

    private final Consumer<Runnable> async;

    private final Function<Action, JsonElement> run;

    private final Duration answer;

    private final Duration finish;

    private final Duration again;

    private final AtomicBoolean opened = new AtomicBoolean();

    /** When it was opened by the clock of the network. */
    private volatile Instant openedAt;

    /** Whether answers can arrive. */
    private volatile boolean reading;

    /** The requests sent and not finished by id. */
    private final Map<String, Asked> asked = new ConcurrentHashMap<>();

    /** The requests run lately by id. */
    private final Map<String, Instant> seen = new ConcurrentHashMap<>();

    /**
     * @param server this server's name
     * @param joined whether this server holds its name
     * @param async  runs a task off the reading thread
     * @param run    runs an action here and returns its result
     */
    public Mailbox(Network network, String server, BooleanSupplier joined, Consumer<Runnable> async,
                   Function<Action, JsonElement> run) {
        this(network, server, joined, async, run, ANSWER, FINISH, AGAIN);
    }

    Mailbox(Network network, String server, BooleanSupplier joined, Consumer<Runnable> async,
            Function<Action, JsonElement> run, Duration answer, Duration finish, Duration again) {
        this.network = network;
        this.server = server;
        this.joined = joined;
        this.async = async;
        this.run = run;
        this.answer = answer;
        this.finish = finish;
        this.again = again;
    }

    /**
     * Starts reading this server's mailbox. Does nothing when it is already read.
     */
    public void open() {

        if (!opened.compareAndSet(false, true)) {
            return;
        }

        network.time().thenCompose(now -> {
            openedAt = now;
            return network.receive(server, this::read);
        }).whenComplete((done, error) -> {

            if (error != null) {
                opened.set(false);
                Logger.warn(CatalogAction.NETWORK, "Could not read the mailbox: " + Errors.rootMessage(error));
                return;
            }

            reading = true;
        });
    }

    /**
     * Asks another server to run an action and waits for the result.
     *
     * <p>Blocks, so it must be called off the main thread.</p>
     *
     * @throws NetworkException if it does not answer
     * @throws InstallException if it cannot do it
     */
    public JsonElement ask(String to, Action action) {

        if (!joined.getAsBoolean() || !reading) {
            throw new NetworkException("This server has not joined the network");
        }

        String id = UUID.randomUUID().toString();
        Asked request = new Asked(to, new CompletableFuture<>(), new CompletableFuture<>());
        asked.put(id, request);

        try {

            send(to, Message.builder()
                    .id(id)
                    .kind(Message.Kind.REQUEST)
                    .action(Json.compact().toJsonTree(action)));

            await(request.received(), answer, to + " did not answer");
            return await(request.done(), finish, to + " has not finished yet");

        } finally {
            asked.remove(id);
        }
    }

    private static <T> T await(CompletableFuture<T> future, Duration time, String late) {

        try {
            return future.get(time.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw new NetworkException(late);
        } catch (ExecutionException e) {

            if (e.getCause() instanceof InstallException refused) {
                throw refused;
            }

            throw new NetworkException("Could not reach Redis: " + Errors.rootMessage(e.getCause()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new NetworkException(late);
        }
    }

    /**
     * Blocks until the network took the message.
     */
    private void send(String to, Message.MessageBuilder message) {

        CompletableFuture<Void> sent = network.time().thenCompose(now -> network.send(to,
                Json.compact().toJson(message
                        .from(server)
                        .sentAt(now)
                        .protocol(Inventory.PROTOCOL)
                        .build()))).toCompletableFuture();

        await(sent, answer, "Redis did not answer");
    }

    /**
     * Reads one message from this server's mailbox.
     */
    private void read(String json) {

        Message message;

        try {
            message = Json.compact().fromJson(json, Message.class);
        } catch (RuntimeException e) {
            Logger.debug(CatalogAction.NETWORK, "Ignored a message that cannot be read.");
            return;
        }

        if (message == null || message.id() == null || message.kind() == null || message.from() == null
                || message.sentAt() == null) {
            return;
        }

        if (message.kind() == Message.Kind.REQUEST) {
            async.accept(() -> answer(message));
            return;
        }

        Asked request = asked.get(message.id());

        // Only the server that was asked can answer.
        if (request == null || !request.to().equals(message.from())) {
            return;
        }

        switch (message.kind()) {
            case DONE -> request.done().complete(message.result());
            case FAILED -> request.done().completeExceptionally(new InstallException(message.error()));
            default -> {
            }
        }

        request.received().complete(null);
    }

    /**
     * Runs a request and answers it. One that is late or was read before gets no answer.
     */
    private void answer(Message request) {

        try {

            Instant now = network.time().toCompletableFuture().join();

            if (!joined.getAsBoolean() || !isNew(request, now)) {
                Logger.debug(CatalogAction.NETWORK, "Ignored an old request from " + request.from() + ".");
                return;
            }

            send(request.from(), Message.builder().id(request.id()).kind(Message.Kind.RECEIVED));
            sendResult(request.from(), result(request).id(request.id()));

        } catch (RuntimeException e) {
            Logger.warn(CatalogAction.NETWORK, "Could not answer " + request.from() + ": "
                    + Errors.rootMessage(e));
        }
    }

    /**
     * Sends a result again while Redis cannot be reached.
     */
    private void sendResult(String to, Message.MessageBuilder result) {

        for (int attempt = 1; ; attempt++) {

            try {
                send(to, result);
                return;
            } catch (NetworkException e) {

                if (attempt == ATTEMPTS) {
                    throw e;
                }

                pause();
            }
        }
    }

    private void pause() {

        try {
            Thread.sleep(again.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new NetworkException("Interrupted");
        }
    }

    private Message.MessageBuilder result(Message request) {

        try {

            if (request.protocol() != Inventory.PROTOCOL) {
                throw new InstallException(server + " runs a Catalog that is not compatible");
            }

            Action action = Json.compact().fromJson(request.action(), Action.class);
            Logger.debug(CatalogAction.NETWORK, (action.by() == null ? "" : action.by() + " on ")
                    + request.from() + " asked for " + action.kind() + ".");

            return Message.builder().kind(Message.Kind.DONE).result(run.apply(action));

        } catch (RuntimeException e) {
            return Message.builder().kind(Message.Kind.FAILED).error(Errors.rootMessage(e));
        }
    }

    /**
     * Whether a request was just sent and never read before.
     */
    private boolean isNew(Message request, Instant now) {

        seen.values().removeIf(sentAt -> sentAt.plus(FRESH.multipliedBy(2)).isBefore(now));

        // The requests read before a restart are forgotten.
        return isFresh(request.sentAt(), now) && !request.sentAt().isBefore(openedAt)
                && seen.putIfAbsent(request.id(), request.sentAt()) == null;
    }

    private static boolean isFresh(Instant sentAt, Instant now) {
        return Duration.between(sentAt, now).abs().compareTo(FRESH) <= 0;
    }

    /**
     * A request waiting for its answers.
     *
     * @param to the server it was sent to
     */
    private record Asked(String to, CompletableFuture<Void> received, CompletableFuture<JsonElement> done) {
    }

}
