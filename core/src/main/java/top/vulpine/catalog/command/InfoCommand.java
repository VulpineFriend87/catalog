package top.vulpine.catalog.command;

import revxrsal.commands.annotation.Description;
import revxrsal.commands.annotation.Named;
import revxrsal.commands.annotation.Subcommand;
import revxrsal.commands.annotation.SuggestWith;
import revxrsal.commands.orphan.OrphanCommand;
import top.vulpine.catalog.command.argument.Caller;
import top.vulpine.catalog.command.argument.Suggestions;
import top.vulpine.catalog.command.permission.RequiresPermission;
import top.vulpine.catalog.command.service.Scopes;

/**
 * {@code /catalog info}.
 */
public final class InfoCommand implements OrphanCommand {

    private final Scopes scopes;

    public InfoCommand(Scopes scopes) {
        this.scopes = scopes;
    }

    @Subcommand({"info", "on <server> info"})
    @Description("Details for any plugin")
    @RequiresPermission("command.info")
    public void info(Caller caller,
                     @Named("plugin") @SuggestWith(Suggestions.Tracked.class) String query) {

        scopes.run(caller, scope -> scope.screens().showProject(caller.viewer(), query));
    }

}
