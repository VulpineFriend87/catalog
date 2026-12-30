package top.vulpine.catalog.command;

import revxrsal.commands.annotation.Description;
import revxrsal.commands.annotation.Named;
import revxrsal.commands.annotation.Subcommand;
import revxrsal.commands.annotation.SuggestWith;
import revxrsal.commands.orphan.OrphanCommand;
import top.vulpine.catalog.Catalog;
import top.vulpine.catalog.Errors;
import top.vulpine.catalog.command.argument.Suggestions;
import top.vulpine.catalog.command.navigation.ClickContext;
import top.vulpine.catalog.command.navigation.Press;
import top.vulpine.catalog.command.permission.RequiresPermission;
import top.vulpine.catalog.command.screen.Outcomes;
import top.vulpine.catalog.command.screen.RemovePage;
import top.vulpine.catalog.command.screen.widget.Format;
import top.vulpine.catalog.command.service.Chat;
import top.vulpine.catalog.command.service.Confirmations;
import top.vulpine.catalog.command.service.Lookup;
import top.vulpine.catalog.command.service.Redraw;
import top.vulpine.catalog.jar.model.InstalledJar;
import top.vulpine.catalog.platform.Viewer;
import top.vulpine.catalog.server.Server;
import top.vulpine.catalog.tracking.Dependents;
import top.vulpine.catalog.tracking.model.TrackedPlugin;
import top.vulpine.catalog.trash.TrashBin;

import java.util.List;

import static top.vulpine.catalog.command.service.Chat.send;

/**
 * {@code /catalog uninstall}, {@code untrack} and {@code track}.
 */
public final class RemoveCommand implements OrphanCommand {

    private final Server server;

    private final Dependents dependents;

    private final ClickContext context;

    private final Chat chat;

    private final Confirmations confirmations;

    private final Lookup lookup;

    private final Redraw redraw;

    public RemoveCommand(Server server, Dependents dependents, ClickContext context, Chat chat,
                         Confirmations confirmations, Lookup lookup, Redraw redraw) {
        this.server = server;
        this.dependents = dependents;
        this.context = context;
        this.chat = chat;
        this.confirmations = confirmations;
        this.lookup = lookup;
        this.redraw = redraw;
    }

    @Subcommand("uninstall")
    @Description("Moves a plugin to the trash")
    @RequiresPermission("command.uninstall")
    public void uninstall(Viewer viewer,
                          @Named("plugin") @SuggestWith(Suggestions.Tracked.class) String query) {

        TrackedPlugin tracked = lookup.resolve(query);

        if (tracked == null) {
            send(viewer, Outcomes.unknownPlugin(query));
            return;
        }

        if (server.isSelf(tracked)) {
            send(viewer, Outcomes.cannotRemoveSelf(tracked.displayName()));
            return;
        }

        String data = context.take(viewer);
        String name = tracked.displayName();

        chat.runAsync(viewer, () -> {

            try {

                // Asks first only when installed plugins require it.
                if (!confirmations.confirmed(viewer, "remove:" + tracked.projectId(), data)) {

                    List<TrackedPlugin> needing = dependents.of(tracked, server.plugins());

                    if (!needing.isEmpty()) {
                        send(viewer, RemovePage.confirmRemove(tracked, needing, Press.of(data)));
                        return;
                    }
                }

                boolean loaded = !tracked.pendingLoad();

                TrashBin.Result result = server.uninstall(tracked, viewer.name());

                redraw.screen(viewer, Press.screenOf(data));
                send(viewer, Outcomes.removed(name, loaded, result == null ? null : result.entry(),
                        Press.screenOf(data)));

            } catch (Exception e) {
                send(viewer, Outcomes.failed(Errors.rootMessage(e)));
            }
        });
    }

    @Subcommand("untrack")
    @Description("Stops managing a plugin, leaving the jar alone")
    @RequiresPermission("command.untrack")
    public void untrack(Viewer viewer,
                        @Named("plugin") @SuggestWith(Suggestions.Tracked.class) String query) {

        String data = context.take(viewer);

        chat.runAsync(viewer, () -> {

            TrackedPlugin tracked = lookup.resolve(query);

            if (tracked == null) {
                send(viewer, Outcomes.unknownPlugin(query));
                return;
            }

            String name = tracked.displayName();

            // An untracked plugin keeps no staged build.
            if (tracked.pendingRestart()) {
                server.cancelUpdate(tracked, viewer.name());
            }

            server.untrack(tracked, viewer.name());
            redraw.then(viewer, data, Outcomes.untracked(name));
        });
    }

    @Subcommand("track")
    @Description("Manages a plugin Catalog was told to leave alone")
    @RequiresPermission("command.untrack")
    public void track(Viewer viewer,
                      @Named("jar") @SuggestWith(Suggestions.Untracked.class) String query) {

        String data = context.take(viewer);

        chat.runAsync(viewer, () -> {

            InstalledJar jar = lookup.resolveUntracked(query);

            if (jar == null) {
                send(viewer, Outcomes.unknownPlugin(query));
                return;
            }

            if (!server.track(jar, viewer.name())) {
                send(viewer, Outcomes.unknownPlugin(query));
                return;
            }

            redraw.then(viewer, data, Outcomes.tracked(Format.shownName(jar)));
        });
    }

}
