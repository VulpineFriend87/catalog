package top.vulpine.catalog.command.argument;

import org.jetbrains.annotations.NotNull;
import revxrsal.commands.autocomplete.SuggestionProvider;
import revxrsal.commands.command.CommandActor;
import revxrsal.commands.node.ExecutionContext;
import revxrsal.commands.stream.StringStream;
import top.vulpine.catalog.Catalog;
import top.vulpine.catalog.command.permission.CommandPermissions;
import top.vulpine.catalog.command.permission.PathPermission;
import top.vulpine.catalog.command.screen.widget.Format;
import top.vulpine.catalog.history.History;
import top.vulpine.catalog.jar.model.InstalledJar;
import top.vulpine.catalog.network.model.Peer;
import top.vulpine.catalog.platform.Viewer;
import top.vulpine.catalog.server.ServerState;
import top.vulpine.catalog.tracking.model.TrackedPlugin;
import top.vulpine.catalog.trash.model.TrashEntry;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Tab completion for Catalog's arguments.
 *
 * <p>Lamp builds these with their no-arg constructor. They get Catalog from
 * {@code context.lamp().dependency}.</p>
 */
public final class Suggestions {

    private Suggestions() {}

    /** Every jar Catalog could manage but is not. */
    public static final class Untracked implements SuggestionProvider<CommandActor> {

        @Override
        public Collection<String> getSuggestions(@NotNull ExecutionContext<CommandActor> context) {

            List<String> names = new ArrayList<>();

            for (InstalledJar jar : read(context, ServerState::untracked)) {
                names.add(Format.shownName(jar));
            }

            return matching(context, names);
        }

    }

    /** Every plugin the history mentions. */
    public static final class Logged implements SuggestionProvider<CommandActor> {

        @Override
        public Collection<String> getSuggestions(@NotNull ExecutionContext<CommandActor> context) {
            return matching(context, History.plugins(read(context, ServerState::history)));
        }

    }

    /** The kinds of event the history can be narrowed to. */
    public static final class Kinds implements SuggestionProvider<CommandActor> {

        @Override
        public Collection<String> getSuggestions(@NotNull ExecutionContext<CommandActor> context) {

            List<String> kinds = new ArrayList<>();

            for (HistoryKind kind : HistoryKind.values()) {
                kinds.add(kind.label());
            }

            return matching(context, kinds);
        }

    }

    /** The plugins installed anywhere on the network. */
    public static final class NetworkPlugins implements SuggestionProvider<CommandActor> {

        @Override
        public Collection<String> getSuggestions(@NotNull ExecutionContext<CommandActor> context) {

            Set<String> slugs = new TreeSet<>();

            for (Peer peer : known(context)) {

                if (peer.state() == null) {
                    continue;
                }

                for (TrackedPlugin plugin : peer.state().plugins()) {
                    if (plugin.slug() != null) {
                        slugs.add(plugin.slug());
                    }
                }
            }

            return matching(context, List.copyOf(slugs));
        }

    }

    /** Every managed plugin. */
    public static final class Tracked implements SuggestionProvider<CommandActor> {

        @Override
        public Collection<String> getSuggestions(@NotNull ExecutionContext<CommandActor> context) {
            return matching(context, names(context, plugin -> true));
        }

    }

    /** The plugins with an update waiting and {@code all}. */
    public static final class Updatable implements SuggestionProvider<CommandActor> {

        @Override
        public Collection<String> getSuggestions(@NotNull ExecutionContext<CommandActor> context) {

            Set<String> waiting = Set.copyOf(read(context, state -> state.updates().keySet()));
            List<String> names = names(context, plugin -> waiting.contains(plugin.projectId()));

            if (!names.isEmpty()) {
                names.add(0, "all");
            }

            return matching(context, names);
        }

    }

    /** Only the plugins that are not held yet. */
    public static final class Holdable implements SuggestionProvider<CommandActor> {

        @Override
        public Collection<String> getSuggestions(@NotNull ExecutionContext<CommandActor> context) {
            return matching(context, names(context, plugin -> !plugin.isPinned()));
        }

    }

    /** Only the plugins that are held. */
    public static final class Held implements SuggestionProvider<CommandActor> {

        @Override
        public Collection<String> getSuggestions(@NotNull ExecutionContext<CommandActor> context) {
            return matching(context, names(context, TrackedPlugin::isPinned));
        }

    }

    /** The trashed plugins by the name they were removed under. */
    public static final class Trashed implements SuggestionProvider<CommandActor> {

        @Override
        public Collection<String> getSuggestions(@NotNull ExecutionContext<CommandActor> context) {

            List<String> names = new ArrayList<>();

            for (TrashEntry entry : read(context, ServerState::trash)) {
                names.add(quoted(entry.displayName()));
            }

            return matching(context, names);
        }

    }

    /** The trashed plugins and {@code all}. */
    public static final class Discardable implements SuggestionProvider<CommandActor> {

        @Override
        public Collection<String> getSuggestions(@NotNull ExecutionContext<CommandActor> context) {

            List<String> names = new ArrayList<>();

            for (TrashEntry entry : read(context, ServerState::trash)) {
                names.add(quoted(entry.displayName()));
            }

            if (!names.isEmpty()) {
                names.add(0, "all");
            }

            return matching(context, names);
        }

    }

    static Collection<String> servers(Catalog catalog, Viewer viewer, StringStream input) {
        return matching(input, servers(catalog, viewer));
    }

    /**
     * The servers the viewer may run at least one command on.
     */
    static List<String> servers(Catalog catalog, Viewer viewer) {
        return catalog.knownServers().stream()
                .filter(server -> CommandPermissions.allowsAnyOn(viewer, catalog.elsewhere(server)))
                .toList();
    }

    /**
     * Narrows a list of completions to what has been typed so far.
     *
     * <p>Lamp sends server-side suggestions without filtering them by the input.</p>
     */
    private static Collection<String> matching(ExecutionContext<CommandActor> context,
                                               List<String> names) {
        return matching(context.input(), names);
    }

    private static Collection<String> matching(StringStream input, List<String> names) {

        // Brigadier leaves the input at the start of the line.
        if (input.position() == 0) {
            return matching(lastArgument(input.source()), names);
        }

        return matching(input.hasRemaining() ? input.peekRemaining() : "", names);
    }

    /**
     * @return what follows the last space outside quotes
     */
    static String lastArgument(String line) {

        int start = 0;
        boolean quoted = false;

        for (int i = 0; i < line.length(); i++) {

            char character = line.charAt(i);

            if (character == '"') {
                quoted = !quoted;
            } else if (character == ' ' && !quoted) {
                start = i + 1;
            }
        }

        return line.substring(start);
    }

    /**
     * @param typed what has been written for this argument with or without quotes
     * @param names every completion the command could offer
     * @return the ones that start with what was typed
     */
    static List<String> matching(String typed, List<String> names) {

        String wanted = unquoted(typed).toLowerCase(Locale.ROOT);

        if (wanted.isEmpty()) {
            return names;
        }

        List<String> matched = new ArrayList<>();

        for (String name : names) {
            if (unquoted(name).toLowerCase(Locale.ROOT).startsWith(wanted)) {
                matched.add(name);
            }
        }

        return matched;
    }

    /**
     * Drops the opening quote of a name with a space.
     */
    private static String unquoted(String value) {

        String trimmed = value.trim();
        return trimmed.startsWith("\"") ? trimmed.substring(1) : trimmed;
    }

    /**
     * What the server the line is about holds.
     *
     * @return nothing when the line names a server that cannot be read or the actor may not see
     */
    private static <T> List<T> read(ExecutionContext<CommandActor> context,
                                    Function<ServerState, Collection<T>> field) {

        Catalog catalog = context.lamp().dependency(Catalog.class);

        // Lamp has not read the server yet when it completes a flag.
        String[] words = context.input().source().split(" ");

        if (words.length < 3 || !words[1].equalsIgnoreCase("on")) {
            return List.copyOf(field.apply(catalog.getLocal()));
        }

        if (words[2].equalsIgnoreCase(Catalog.EVERY_SERVER)) {

            String chosen = ChosenServers.current();

            return catalog.known().stream()
                    .filter(peer -> peer.state() != null && ChosenServers.include(chosen, peer.name())
                            && PathPermission.allowsOn(context.command(), context.actor(),
                            catalog.elsewhere(peer.name())))
                    .flatMap(peer -> field.apply(peer.state()).stream())
                    .toList();
        }

        String server = catalog.elsewhere(words[2]);

        if (!PathPermission.allowsOn(context.command(), context.actor(), server)) {
            return List.of();
        }

        if (server == null) {
            return List.copyOf(field.apply(catalog.getLocal()));
        }

        for (Peer peer : catalog.known()) {
            if (peer.name().equals(server) && peer.state() != null) {
                return List.copyOf(field.apply(peer.state()));
            }
        }

        return List.of();
    }

    private static List<Peer> known(ExecutionContext<CommandActor> context) {
        return context.lamp().dependency(Catalog.class).known();
    }

    private static List<String> names(ExecutionContext<CommandActor> context, Predicate<TrackedPlugin> filter) {

        Set<String> names = new LinkedHashSet<>();

        for (TrackedPlugin tracked : read(context, ServerState::plugins)) {

            if (filter.test(tracked)) {
                names.add(suggestionFor(tracked));
            }
        }

        return new ArrayList<>(names);
    }

    /**
     * The name a plugin is listed under.
     */
    private static String suggestionFor(TrackedPlugin tracked) {

        String name = tracked.displayName();

        if (name.indexOf(' ') >= 0 && name.indexOf('"') >= 0) {
            return tracked.slug() != null ? tracked.slug() : name;
        }

        return quoted(name);
    }

    private static String quoted(String name) {

        if (name.indexOf(' ') < 0 || name.indexOf('"') >= 0) {
            return name;
        }

        return '"' + name + '"';
    }

}
