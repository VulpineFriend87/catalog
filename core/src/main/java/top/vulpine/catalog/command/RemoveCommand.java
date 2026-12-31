package top.vulpine.catalog.command;

import revxrsal.commands.annotation.Description;
import revxrsal.commands.annotation.Named;
import revxrsal.commands.annotation.Subcommand;
import revxrsal.commands.annotation.SuggestWith;
import revxrsal.commands.orphan.OrphanCommand;
import top.vulpine.catalog.command.argument.Caller;
import top.vulpine.catalog.command.argument.Suggestions;
import top.vulpine.catalog.command.navigation.ClickContext;
import top.vulpine.catalog.command.navigation.Press;
import top.vulpine.catalog.command.permission.RequiresPermission;
import top.vulpine.catalog.command.screen.Outcomes;
import top.vulpine.catalog.command.screen.RemovePage;
import top.vulpine.catalog.command.screen.widget.Format;
import top.vulpine.catalog.command.service.Confirmations;
import top.vulpine.catalog.command.service.Scopes;
import top.vulpine.catalog.jar.model.InstalledJar;
import top.vulpine.catalog.platform.Viewer;
import top.vulpine.catalog.tracking.Dependents;
import top.vulpine.catalog.tracking.model.TrackedPlugin;
import top.vulpine.catalog.trash.model.TrashEntry;

import java.util.List;

import static top.vulpine.catalog.command.service.Chat.send;

/**
 * {@code /catalog uninstall}, {@code untrack} and {@code track}.
 */
public final class RemoveCommand implements OrphanCommand {

    private final Dependents dependents;

    private final ClickContext context;

    private final Confirmations confirmations;

    private final Scopes scopes;

    public RemoveCommand(Dependents dependents, ClickContext context, Confirmations confirmations,
                         Scopes scopes) {
        this.dependents = dependents;
        this.context = context;
        this.confirmations = confirmations;
        this.scopes = scopes;
    }

    @Subcommand({"uninstall", "on <server> uninstall"})
    @Description("Moves a plugin to the trash")
    @RequiresPermission(value = "command.uninstall", acts = true)
    public void uninstall(Caller caller,
                          @Named("plugin") @SuggestWith(Suggestions.Tracked.class) String query) {

        Viewer viewer = caller.viewer();
        String data = context.take(viewer);

        scopes.act(caller, query, (scope, tracked) -> {

            String name = tracked.displayName();

            if (scope.server().isSelf(tracked)) {
                send(viewer, Outcomes.cannotRemoveSelf(name));
                return;
            }

            // Asks first only when installed plugins require it.
            if (!confirmations.confirmed(viewer, scope.on("/catalog uninstall " + tracked.projectId()), data)) {

                List<TrackedPlugin> needing = dependents.of(tracked, scope.server().plugins());

                if (!needing.isEmpty()) {
                    send(viewer, RemovePage.confirmRemove(tracked, needing, Press.of(data), scope.name()));
                    return;
                }
            }

            boolean loaded = !tracked.pendingLoad();
            TrashEntry entry = scope.server().uninstall(tracked, viewer.name());

            scope.redraw().then(viewer, data, Outcomes.removed(name, loaded, entry, Press.screenOf(data),
                    scope.name()));
        });
    }

    @Subcommand({"untrack", "on <server> untrack"})
    @Description("Stops managing a plugin, leaving the jar alone")
    @RequiresPermission(value = "command.untrack", acts = true)
    public void untrack(Caller caller,
                        @Named("plugin") @SuggestWith(Suggestions.Tracked.class) String query) {

        Viewer viewer = caller.viewer();
        String data = context.take(viewer);

        scopes.act(caller, query, (scope, tracked) -> {
            scope.server().untrack(tracked, viewer.name());
            scope.redraw().then(viewer, data, Outcomes.untracked(tracked.displayName()));
        });
    }

    @Subcommand({"track", "on <server> track"})
    @Description("Manages a plugin Catalog was told to leave alone")
    @RequiresPermission(value = "command.untrack", acts = true)
    public void track(Caller caller,
                      @Named("jar") @SuggestWith(Suggestions.Untracked.class) String query) {

        Viewer viewer = caller.viewer();
        String data = context.take(viewer);

        scopes.act(caller, scope -> {

            InstalledJar jar = scope.lookup().resolveUntracked(query);

            if (jar == null || !scope.server().track(jar, viewer.name())) {
                send(viewer, Outcomes.unknownPlugin(query));
                return;
            }

            scope.redraw().then(viewer, data, Outcomes.tracked(Format.shownName(jar)));
        });
    }

}
