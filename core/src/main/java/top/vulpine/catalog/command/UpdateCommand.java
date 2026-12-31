package top.vulpine.catalog.command;

import revxrsal.commands.annotation.Description;
import revxrsal.commands.annotation.Named;
import revxrsal.commands.annotation.Subcommand;
import revxrsal.commands.annotation.SuggestWith;
import revxrsal.commands.orphan.OrphanCommand;
import top.vulpine.catalog.command.argument.Caller;
import top.vulpine.catalog.command.argument.Suggestions;
import top.vulpine.catalog.command.navigation.ClickContext;
import top.vulpine.catalog.command.permission.RequiresPermission;
import top.vulpine.catalog.command.screen.Outcomes;
import top.vulpine.catalog.command.service.Everywhere;
import top.vulpine.catalog.command.service.Scopes;
import top.vulpine.catalog.platform.Viewer;

import static top.vulpine.catalog.command.service.Chat.send;

/**
 * {@code /catalog update} and {@code cancel}.
 */
public final class UpdateCommand implements OrphanCommand {

    private final ClickContext context;

    private final Scopes scopes;

    private final Everywhere everywhere;

    public UpdateCommand(ClickContext context, Scopes scopes, Everywhere everywhere) {
        this.context = context;
        this.scopes = scopes;
        this.everywhere = everywhere;
    }

    @Subcommand({"update", "on <server> update", "on all update"})
    @Description("Download an update and apply it at the next restart")
    @RequiresPermission(value = "command.update", acts = true)
    public void update(Caller caller,
                       @Named("plugin") @SuggestWith(Suggestions.Updatable.class) String query) {

        Viewer viewer = caller.viewer();
        String wanted = ClickContext.strip(query);
        String data = context.take(viewer);

        if (caller.several()) {

            if (wanted.equalsIgnoreCase("all")) {
                everywhere.updateAll(caller, data);
            } else {
                everywhere.change(caller, wanted, data,
                        (scope, tracked) -> scope.installs().stageUpdate(viewer, tracked));
            }

            return;
        }

        if (wanted.equalsIgnoreCase("all")) {
            scopes.act(caller, scope -> scope.installs().updateAll(viewer, data));
            return;
        }

        scopes.act(caller, wanted, (scope, tracked) -> scope.installs().runUpdate(viewer, tracked, data));
    }

    @Subcommand({"cancel", "on <server> cancel"})
    @Description("Drop a downloaded update")
    @RequiresPermission(value = "command.update", acts = true)
    public void cancel(Caller caller,
                       @Named("plugin") @SuggestWith(Suggestions.Tracked.class) String query) {

        Viewer viewer = caller.viewer();
        String data = context.take(viewer);

        scopes.act(caller, query, (scope, tracked) -> {

            if (!tracked.pendingRestart()) {
                send(viewer, Outcomes.nothingStaged(tracked.displayName()));
                return;
            }

            if (!scope.server().cancelUpdate(tracked, viewer.name())) {
                send(viewer, Outcomes.failed("Could not delete the downloaded build for "
                        + tracked.displayName() + ", see the console."));
                return;
            }

            scope.redraw().then(viewer, data, Outcomes.cancelled(tracked.displayName()));
        });
    }

}
