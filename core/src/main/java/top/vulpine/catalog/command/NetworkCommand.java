package top.vulpine.catalog.command;

import revxrsal.commands.annotation.Default;
import revxrsal.commands.annotation.Description;
import revxrsal.commands.annotation.Flag;
import revxrsal.commands.annotation.Named;
import revxrsal.commands.annotation.Subcommand;
import revxrsal.commands.annotation.SuggestWith;
import revxrsal.commands.orphan.OrphanCommand;
import top.vulpine.catalog.command.argument.Suggestions;
import top.vulpine.catalog.command.navigation.ClickContext;
import top.vulpine.catalog.command.navigation.Press;
import top.vulpine.catalog.command.permission.RequiresPermission;
import top.vulpine.catalog.command.service.Chat;
import top.vulpine.catalog.command.service.Screens;
import top.vulpine.catalog.platform.Viewer;

import static top.vulpine.catalog.command.service.Chat.send;

/**
 * {@code /catalog network} and {@code servers}.
 */
public final class NetworkCommand implements OrphanCommand {

    private final ClickContext context;

    private final Chat chat;

    private final Screens screens;

    public NetworkCommand(ClickContext context, Chat chat, Screens screens) {
        this.context = context;
        this.chat = chat;
        this.screens = screens;
    }

    @Subcommand("network")
    @Description("The servers on the network")
    @RequiresPermission("command.network")
    public void network(Viewer viewer) {

        context.take(viewer);
        chat.runAsync(viewer, () -> screens.showNetwork(viewer));
    }

    @Subcommand("servers")
    @Description("Where a plugin is installed")
    @RequiresPermission("command.network")
    public void servers(Viewer viewer,
                        @Named("plugin") @SuggestWith(Suggestions.NetworkPlugins.class) String plugin,
                        @Flag("page") @Default("1") int page) {

        String from = Press.screenOf(context.take(viewer));
        chat.runAsync(viewer, () -> screens.showServers(viewer, plugin, from, Math.max(page, 1)));
    }

}
