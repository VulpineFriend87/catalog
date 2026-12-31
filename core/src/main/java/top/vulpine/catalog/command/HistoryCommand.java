package top.vulpine.catalog.command;

import net.kyori.adventure.text.Component;
import revxrsal.commands.annotation.Default;
import revxrsal.commands.annotation.Description;
import revxrsal.commands.annotation.Flag;
import revxrsal.commands.annotation.Optional;
import revxrsal.commands.annotation.Subcommand;
import revxrsal.commands.annotation.SuggestWith;
import revxrsal.commands.orphan.OrphanCommand;
import top.vulpine.catalog.Catalog;
import top.vulpine.catalog.command.argument.Caller;
import top.vulpine.catalog.command.argument.HistoryKind;
import top.vulpine.catalog.command.argument.Suggestions;
import top.vulpine.catalog.command.navigation.ClickContext;
import top.vulpine.catalog.command.permission.RequiresPermission;
import top.vulpine.catalog.command.screen.HistoryPage;
import top.vulpine.catalog.command.screen.Outcomes;
import top.vulpine.catalog.command.service.Everywhere;
import top.vulpine.catalog.command.service.Scopes;
import top.vulpine.catalog.history.History;
import top.vulpine.catalog.history.HistoryEntry;
import top.vulpine.catalog.platform.Viewer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

import static top.vulpine.catalog.command.service.Chat.send;

/**
 * {@code /catalog history}.
 */
public final class HistoryCommand implements OrphanCommand {

    private final ClickContext context;

    private final Scopes scopes;

    private final Everywhere everywhere;

    public HistoryCommand(ClickContext context, Scopes scopes, Everywhere everywhere) {
        this.context = context;
        this.scopes = scopes;
        this.everywhere = everywhere;
    }

    @Subcommand({"history", "on <server> history", "on all history"})
    @Description("What Catalog has done")
    @RequiresPermission("command.history")
    public void history(Caller caller,
                        @Optional @Flag(value = "plugin", shorthand = 'l')
                        @SuggestWith(Suggestions.Logged.class) String which,
                        @Optional @Flag("author") String author,
                        @Optional @Flag("event") @SuggestWith(Suggestions.Kinds.class) String event,
                        @Flag("page") @Default("1") int page) {

        Viewer viewer = caller.viewer();
        context.take(viewer);

        Wanted wanted = new Wanted(which, author, event, Math.max(page, 1));

        if (caller.several()) {

            everywhere.run(caller, peers -> {

                List<Log> logs = peers.stream().filter(peer -> peer.state() != null)
                        .map(peer -> new Log(peer.name(), peer.state().history())).toList();

                show(viewer, wanted, logs, caller.server(), true, lines -> everywhere.show(viewer, lines));
            });

            return;
        }

        scopes.run(caller, scope -> show(viewer, wanted, List.of(new Log(null, scope.server().history())),
                scope.name(), scope.screens().networked(), lines -> scope.screens().show(viewer, lines)));
    }

    /**
     * What the log is narrowed to. Null and blank keep everything.
     */
    private record Wanted(String plugin, String author, String event, int page) {
    }

    /**
     * @param server the name its rows show, or null for none
     */
    private record Log(String server, List<HistoryEntry> entries) {
    }

    /**
     * Shows several logs as one. Tells the viewer when a filter names nothing.
     *
     * @param server the server the screen is about, or null for this one
     */
    private static void show(Viewer viewer, Wanted wanted, List<Log> logs, String server, boolean networked,
                             Consumer<List<Component>> screen) {

        String projectId = null;
        HistoryKind kind = null;
        List<String> label = new ArrayList<>();
        StringBuilder command = new StringBuilder("/catalog history");

        if (given(wanted.plugin())) {

            // The log still knows plugins that have been removed.
            projectId = logs.stream().map(log -> History.projectIdFor(log.entries(), wanted.plugin()))
                    .filter(Objects::nonNull).findFirst().orElse(null);

            if (projectId == null) {
                send(viewer, Outcomes.unknownPlugin(wanted.plugin()));
                return;
            }

            label.add(wanted.plugin());
            command.append(" --plugin ").append(wanted.plugin());
        }

        if (given(wanted.author())) {
            label.add(wanted.author());
            command.append(" --author ").append(wanted.author());
        }

        if (given(wanted.event())) {

            kind = HistoryKind.named(wanted.event());

            if (kind == null) {
                send(viewer, Outcomes.unknownKind(wanted.event()));
                return;
            }

            label.add(kind.label());
            command.append(" --event ").append(kind.label());
        }

        List<HistoryPage.Logged> rows = new ArrayList<>();

        for (Log log : logs) {
            for (HistoryEntry entry : History.filter(log.entries(), projectId, wanted.author())) {
                if (kind == null || kind.covers(entry.event())) {
                    rows.add(new HistoryPage.Logged(entry, log.server()));
                }
            }
        }

        // Each log is already sorted.
        if (logs.size() > 1) {
            rows.sort(Comparator.comparing((HistoryPage.Logged row) -> row.entry().at()).reversed());
        }

        screen.accept(HistoryPage.history(rows, wanted.page(), label.isEmpty() ? null : String.join(", ", label),
                command.toString(), server, networked));
    }

    private static boolean given(String filter) {
        return filter != null && !filter.isBlank();
    }

}
