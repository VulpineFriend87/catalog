package top.vulpine.catalog.command.service;

import net.kyori.adventure.text.Component;
import top.vulpine.catalog.Catalog;
import top.vulpine.catalog.command.Commands;
import top.vulpine.catalog.command.permission.Permitted;
import top.vulpine.catalog.command.screen.Outcomes;
import top.vulpine.catalog.platform.Viewer;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/**
 * Sends screens and runs command work off the main thread.
 */
public final class Chat {

    /** How long a command waits before saying it is still waiting. */
    private static final Duration PATIENCE = Duration.ofSeconds(2);

    private static final ScheduledExecutorService TIMER = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "Catalog patience");
        thread.setDaemon(true);
        return thread;
    });

    private final Catalog catalog;

    public Chat(Catalog catalog) {
        this.catalog = catalog;
    }

    /**
     * Runs a command's work off the main thread. A notice follows once it takes {@link #PATIENCE}.
     */
    public void runAsync(Viewer viewer, Runnable work) {
        runAsync(viewer, Outcomes.stillWaiting("Modrinth"), work);
    }

    /**
     * @param notice what follows once it takes {@link #PATIENCE}
     */
    public void runAsync(Viewer viewer, Component notice, Runnable work) {

        catalog.getPlatform().async(() -> {

            ScheduledFuture<?> waiting = TIMER.schedule(() -> send(viewer, notice),
                    PATIENCE.toMillis(), TimeUnit.MILLISECONDS);

            try {
                work.run();
            } finally {
                waiting.cancel(false);
            }
        });
    }

    /**
     * Sends a screen as this viewer can use it.
     */
    public static void send(Viewer viewer, List<Component> lines) {
        send(viewer, lines, command -> true);
    }

    /**
     * @param offered whether a button's command can run at all
     */
    public static void send(Viewer viewer, List<Component> lines, Predicate<String> offered) {

        viewer.send(Component.empty());

        boolean removed = false;

        for (Component line : lines) {

            Component shown = Commands.PERMISSIONS.shown(viewer, line, offered);

            // The empty line after a removed one goes with it.
            if (shown != null && !(removed && Permitted.isBlank(shown))) {
                viewer.send(shown);
            }

            removed = shown == null;
        }
    }

    public static void send(Viewer viewer, Component line) {
        send(viewer, List.of(line));
    }

}
