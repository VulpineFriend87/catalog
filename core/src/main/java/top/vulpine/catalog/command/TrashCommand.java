package top.vulpine.catalog.command;

import revxrsal.commands.annotation.Default;
import revxrsal.commands.annotation.Description;
import revxrsal.commands.annotation.Flag;
import revxrsal.commands.annotation.Named;
import revxrsal.commands.annotation.Subcommand;
import revxrsal.commands.annotation.SuggestWith;
import revxrsal.commands.orphan.OrphanCommand;
import top.vulpine.catalog.command.argument.Caller;
import top.vulpine.catalog.command.argument.Suggestions;
import top.vulpine.catalog.command.navigation.ClickContext;
import top.vulpine.catalog.command.permission.RequiresPermission;
import top.vulpine.catalog.command.screen.Outcomes;
import top.vulpine.catalog.command.screen.TrashPage;
import top.vulpine.catalog.command.service.Confirmations;
import top.vulpine.catalog.command.service.Scope;
import top.vulpine.catalog.command.service.Scopes;
import top.vulpine.catalog.platform.Viewer;
import top.vulpine.catalog.trash.model.TrashEntry;

import static top.vulpine.catalog.command.service.Chat.send;

/**
 * {@code /catalog trash} and its subcommands.
 */
public final class TrashCommand implements OrphanCommand {

    private final ClickContext context;

    private final Confirmations confirmations;

    private final Scopes scopes;

    public TrashCommand(ClickContext context, Confirmations confirmations, Scopes scopes) {
        this.context = context;
        this.confirmations = confirmations;
        this.scopes = scopes;
    }

    @Subcommand({"trash", "on <server> trash"})
    @Description("Show plugins you have removed")
    @RequiresPermission("command.trash")
    public void trash(Caller caller,
                      @Flag("page") @Default("1") int page) {
        scopes.run(caller, scope -> scope.screens().showTrash(caller.viewer(), Math.max(page, 1)));
    }

    /**
     * Restores a trashed plugin.
     */
    @Subcommand({"trash restore", "on <server> trash restore"})
    @Description("Put a removed plugin back")
    @RequiresPermission(value = "command.trash", acts = true)
    public void restore(Caller caller,
                        @Named("removal") @SuggestWith(Suggestions.Trashed.class) String query) {

        Viewer viewer = caller.viewer();
        String data = context.take(viewer);

        scopes.act(caller, scope -> {

            TrashEntry entry = scope.lookup().resolveTrashed(query);

            if (entry == null) {
                send(viewer, Outcomes.nothingToRestore());
                return;
            }

            boolean tracked = scope.server().restore(entry, viewer.name());
            scope.redraw().then(viewer, data, Outcomes.restored(entry.displayName(), tracked));
        });
    }

    /**
     * Deletes one trash entry or all of them.
     */
    @Subcommand({"trash delete", "on <server> trash delete"})
    @Description("Delete a removal permanently")
    @RequiresPermission(value = "command.trash", acts = true)
    public void delete(Caller caller,
                       @Named("removal") @SuggestWith(Suggestions.Discardable.class) String query) {

        Viewer viewer = caller.viewer();
        String data = context.take(viewer);

        if ("all".equalsIgnoreCase(ClickContext.strip(query).trim())) {
            scopes.act(caller, scope -> emptyTrash(viewer, scope, data));
            return;
        }

        scopes.act(caller, scope -> {

            TrashEntry entry = scope.lookup().resolveTrashed(query);

            if (entry == null) {
                send(viewer, Outcomes.nothingToRestore());
                return;
            }

            scope.server().discardTrashed(entry, viewer.name());
            scope.redraw().then(viewer, data, Outcomes.discarded(entry.displayName()));
        });
    }

    private void emptyTrash(Viewer viewer, Scope scope, String data) {

        int waiting = scope.server().trash().size();

        if (waiting == 0) {
            send(viewer, Outcomes.trashAlreadyEmpty());
            return;
        }

        if (!confirmations.confirmed(viewer, scope.on("/catalog trash delete all"), data)) {
            send(viewer, TrashPage.confirmEmpty(waiting, scope.name()));
            return;
        }

        int deleted = scope.server().emptyTrash(viewer.name());
        scope.redraw().then(viewer, data, Outcomes.emptied(deleted));
    }

}
