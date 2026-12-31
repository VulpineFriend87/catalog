package top.vulpine.catalog.command;

import revxrsal.commands.orphan.OrphanCommand;
import revxrsal.commands.orphan.OrphanRegistry;
import revxrsal.commands.orphan.Orphans;
import top.vulpine.catalog.Catalog;
import top.vulpine.catalog.command.navigation.ClickContext;
import top.vulpine.catalog.command.permission.CommandPermissions;
import top.vulpine.catalog.command.service.Chat;
import top.vulpine.catalog.command.service.Confirmations;
import top.vulpine.catalog.command.service.Everywhere;
import top.vulpine.catalog.command.service.Scopes;
import top.vulpine.catalog.modrinth.ModrinthClient;
import top.vulpine.catalog.tracking.Dependents;

import java.util.ArrayList;
import java.util.List;

/**
 * The {@code /catalog} subcommands.
 */
public final class Commands {

    /** The names the command answers to. */
    public static final List<String> ROOTS = List.of("catalog", "ctlg", "cata", "ctl", "clg");

    /** The classes holding the subcommands. */
    public static final List<Class<?>> TYPES = List.of(
            CatalogCommand.class, ListCommand.class, InfoCommand.class, VersionsCommand.class,
            InstallCommand.class, UpdateCommand.class, RemoveCommand.class, TrashCommand.class,
            SettingsCommand.class, HistoryCommand.class, SearchCommand.class, NetworkCommand.class,
            SeveralCommand.class);

    /** The permission each subcommand needs. */
    public static final CommandPermissions PERMISSIONS = CommandPermissions.of(ROOTS, TYPES);

    /**
     * How many words a free-form argument followed by a flag reads.
     *
     * <p>Lamp only allows a greedy parameter last. A capped list counts as not greedy.</p>
     */
    public static final int MAX_WORDS = 12;

    private final List<OrphanCommand> commands;

    public Commands(Catalog catalog, ClickContext context) {

        Chat chat = new Chat(catalog);
        Confirmations confirmations = new Confirmations();
        ModrinthClient modrinth = catalog.getModrinth();
        Dependents dependents = new Dependents(hashes -> modrinth.identify(hashes).join());
        Scopes scopes = new Scopes(catalog, chat, confirmations);
        Everywhere everywhere = new Everywhere(catalog, chat, confirmations, scopes);

        this.commands = List.of(
                new CatalogCommand(catalog),
                new ListCommand(context, scopes, everywhere),
                new InfoCommand(scopes),
                new VersionsCommand(catalog, context, confirmations, scopes),
                new InstallCommand(context, scopes),
                new UpdateCommand(context, scopes, everywhere),
                new RemoveCommand(dependents, context, confirmations, scopes),
                new TrashCommand(context, confirmations, scopes),
                new SettingsCommand(context, scopes, everywhere),
                new HistoryCommand(context, scopes, everywhere),
                new SearchCommand(scopes),
                new NetworkCommand(context, chat, scopes.here().screens()),
                new SeveralCommand(catalog, context));
    }

    /**
     * @return the registrations for Lamp
     */
    public List<OrphanRegistry> registries() {

        List<OrphanRegistry> registries = new ArrayList<>();

        for (OrphanCommand command : commands) {
            registries.add(Orphans.path(ROOTS.toArray(String[]::new)).handler(command));
        }

        return registries;
    }

}
