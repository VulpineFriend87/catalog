package top.vulpine.catalog.command;

import revxrsal.commands.annotation.Default;
import revxrsal.commands.annotation.Description;
import revxrsal.commands.annotation.Flag;
import revxrsal.commands.annotation.Named;
import revxrsal.commands.annotation.Sized;
import revxrsal.commands.annotation.Subcommand;
import revxrsal.commands.orphan.OrphanCommand;
import top.vulpine.catalog.command.argument.Caller;
import top.vulpine.catalog.command.permission.RequiresPermission;
import top.vulpine.catalog.command.service.Scopes;

import java.util.List;

/**
 * {@code /catalog search}.
 */
public final class SearchCommand implements OrphanCommand {

    private final Scopes scopes;

    public SearchCommand(Scopes scopes) {
        this.scopes = scopes;
    }

    @Subcommand({"search", "on <server> search"})
    @Description("Find plugins on Modrinth")
    @RequiresPermission("command.search")
    public void search(Caller caller,
                       @Named("query") @Sized(max = Commands.MAX_WORDS) List<String> query,
                       @Flag("page") @Default("1") int page) {
        scopes.run(caller, scope ->
                scope.screens().showSearch(caller.viewer(), String.join(" ", query), Math.max(page, 1)));
    }

}
