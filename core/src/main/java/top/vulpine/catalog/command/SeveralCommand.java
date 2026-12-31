package top.vulpine.catalog.command;

import revxrsal.commands.annotation.Description;
import revxrsal.commands.annotation.Named;
import revxrsal.commands.annotation.Subcommand;
import revxrsal.commands.annotation.SuggestWith;
import revxrsal.commands.command.CommandActor;
import revxrsal.commands.orphan.OrphanCommand;
import top.vulpine.catalog.Catalog;
import top.vulpine.catalog.command.argument.Caller;
import top.vulpine.catalog.command.argument.ChosenServers;
import top.vulpine.catalog.command.argument.SeveralLine;
import top.vulpine.catalog.command.argument.SeveralSuggestions;
import top.vulpine.catalog.command.navigation.ClickContext;
import top.vulpine.catalog.command.permission.CommandPermissions;
import top.vulpine.catalog.command.permission.RequiresPermission;
import top.vulpine.catalog.command.screen.Outcomes;

import java.util.List;

import static top.vulpine.catalog.command.service.Chat.send;

/**
 * {@code /catalog on folia and paper}.
 *
 * <p>Lamp has no path for a list of servers. The rest of the line runs as a command of its own.</p>
 */
public final class SeveralCommand implements OrphanCommand {

    private final Catalog catalog;

    private final ClickContext context;

    public SeveralCommand(Catalog catalog, ClickContext context) {
        this.catalog = catalog;
        this.context = context;
    }

    @Subcommand("on <server> " + ChosenServers.AND)
    @Description("Run a command on several servers")
    @RequiresPermission(CommandPermissions.ANY)
    public void on(Caller first, CommandActor actor,
                   @Named("servers") @SuggestWith(SeveralSuggestions.class) String rest) {

        String name = first.server() == null ? catalog.getServerName() : first.server();
        SeveralLine line = SeveralLine.read(name, rest);
        List<String> known = catalog.knownServers();

        for (String server : line.servers()) {
            if (!known.contains(server)) {
                send(first.viewer(), Outcomes.unknownServer(server));
                return;
            }
        }

        String screen = context.take(first.viewer());

        if (line.servers().size() == 1) {
            context.run(actor, screen, line.on(name));
            return;
        }

        ChosenServers.during(line.servers(), () -> context.run(actor, screen, line.on(Catalog.EVERY_SERVER)));
    }

}
