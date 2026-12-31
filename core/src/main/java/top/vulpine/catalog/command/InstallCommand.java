package top.vulpine.catalog.command;

import revxrsal.commands.annotation.Description;
import revxrsal.commands.annotation.Named;
import revxrsal.commands.annotation.Optional;
import revxrsal.commands.annotation.Single;
import revxrsal.commands.annotation.Subcommand;
import revxrsal.commands.annotation.Switch;
import revxrsal.commands.orphan.OrphanCommand;
import top.vulpine.catalog.command.argument.Caller;
import top.vulpine.catalog.command.navigation.ClickContext;
import top.vulpine.catalog.command.permission.RequiresPermission;
import top.vulpine.catalog.command.service.Scopes;
import top.vulpine.catalog.platform.Viewer;

/**
 * {@code /catalog install}.
 */
public final class InstallCommand implements OrphanCommand {

    private final ClickContext context;

    private final Scopes scopes;

    public InstallCommand(ClickContext context, Scopes scopes) {
        this.context = context;
        this.scopes = scopes;
    }

    @Subcommand({"install", "on <server> install"})
    @Description("Install a plugin from Modrinth")
    @RequiresPermission(value = "command.install", acts = true)
    public void install(Caller caller, @Named("plugin") @Single String query,
                        @Optional @Named("version") String wanted,
                        @Switch("incompatible") boolean incompatible) {

        Viewer viewer = caller.viewer();
        String data = context.take(viewer);

        String named = wanted == null || ClickContext.strip(wanted).isEmpty()
                ? null : ClickContext.strip(wanted);

        scopes.act(caller, scope -> scope.installs().runInstall(viewer, query, named, incompatible, data));
    }

}
