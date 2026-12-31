package top.vulpine.catalog.command;

import revxrsal.commands.annotation.Description;
import revxrsal.commands.annotation.Subcommand;
import revxrsal.commands.annotation.Switch;
import revxrsal.commands.orphan.OrphanCommand;
import top.vulpine.catalog.command.argument.Caller;
import top.vulpine.catalog.command.argument.ListFilter;
import top.vulpine.catalog.command.navigation.ClickContext;
import top.vulpine.catalog.command.navigation.Screen;
import top.vulpine.catalog.command.permission.RequiresPermission;
import top.vulpine.catalog.command.service.Everywhere;
import top.vulpine.catalog.command.service.Scopes;

import java.util.EnumSet;
import java.util.Set;

/**
 * {@code /catalog list}.
 */
public final class ListCommand implements OrphanCommand {

    private final ClickContext context;

    private final Scopes scopes;

    private final Everywhere everywhere;

    public ListCommand(ClickContext context, Scopes scopes, Everywhere everywhere) {
        this.context = context;
        this.scopes = scopes;
        this.everywhere = everywhere;
    }

    // Four switches at most. Lamp chains more than four in declaration order. The client then
    // rejects a switch typed after a later one.
    @Subcommand({"list", "on <server> list"})
    @Description("Managed plugins")
    @RequiresPermission("command.list")
    public void list(Caller caller,
                     @Switch("updates") boolean updates,
                     @Switch("restart") boolean restart,
                     @Switch("held") boolean held,
                     @Switch(value = "untracked", shorthand = 'n') boolean untracked) {

        boolean refresh = refreshes(caller);
        Set<ListFilter> filters = filters(updates, restart, held, untracked);
        scopes.run(caller, scope -> scope.screens().showList(caller.viewer(), refresh, filters));
    }

    @Subcommand("on <server>")
    @Description("Managed plugins on another server")
    @RequiresPermission("command.list")
    public void on(Caller caller) {
        list(caller, false, false, false, false);
    }

    @Subcommand("on all list")
    @Description("Managed plugins on every server")
    @RequiresPermission("command.list")
    public void listAll(Caller caller,
                        @Switch("updates") boolean updates,
                        @Switch("restart") boolean restart,
                        @Switch("held") boolean held) {
        everywhere.showList(caller, refreshes(caller), filters(updates, restart, held, false));
    }

    @Subcommand("on all")
    @Description("Managed plugins on every server")
    @RequiresPermission("command.list")
    public void onAll(Caller caller) {
        listAll(caller, false, false, false);
    }

    /**
     * Whether to ask Modrinth again. A filter button reuses its last answer.
     */
    private boolean refreshes(Caller caller) {
        return !(Screen.parse(context.take(caller.viewer())) instanceof Screen.ListScreen);
    }

    private static Set<ListFilter> filters(boolean updates, boolean restart, boolean held,
                                           boolean untracked) {

        Set<ListFilter> filters = EnumSet.noneOf(ListFilter.class);

        if (updates) {
            filters.add(ListFilter.UPDATES);
        }

        if (restart) {
            filters.add(ListFilter.RESTART);
        }

        if (held) {
            filters.add(ListFilter.HELD);
        }

        if (untracked) {
            filters.add(ListFilter.UNTRACKED);
        }

        return filters;
    }

}
