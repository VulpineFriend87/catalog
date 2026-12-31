package top.vulpine.catalog.command.argument;

import org.jetbrains.annotations.NotNull;
import revxrsal.commands.autocomplete.SuggestionProvider;
import revxrsal.commands.command.CommandActor;
import revxrsal.commands.node.ExecutionContext;
import top.vulpine.catalog.Catalog;
import top.vulpine.catalog.command.Commands;
import top.vulpine.catalog.command.permission.PathPermission;
import top.vulpine.catalog.command.screen.widget.Widgets;
import top.vulpine.catalog.platform.Viewer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Completes the servers after {@code /catalog on folia and} and the command that follows them.
 */
public final class SeveralSuggestions implements SuggestionProvider<CommandActor> {

    /** {@code catalog on folia and} and the rest of the line. */
    private static final int WORDS = 5;

    @Override
    public Collection<String> getSuggestions(@NotNull ExecutionContext<CommandActor> context) {

        String line = context.input().source();
        String[] words = line.split(" ", WORDS);

        if (words.length < WORDS) {
            return List.of();
        }

        String rest = words[WORDS - 1];
        String word = Suggestions.lastArgument(line);
        // A completion replaces the whole rest of the line.
        String kept = rest.substring(0, rest.length() - word.length());

        return complete(context, SeveralLine.typed(words[2], rest), word).stream()
                .map(completion -> kept + completion).toList();
    }

    private static List<String> complete(ExecutionContext<CommandActor> context, SeveralLine line, String word) {

        Catalog catalog = context.lamp().dependency(Catalog.class);
        Viewer viewer = PathPermission.viewer(context.command(), context.actor());

        List<String> left = new ArrayList<>(Suggestions.servers(catalog, viewer));
        left.removeAll(line.servers());

        if (line.asks()) {
            return Suggestions.matching(word, left);
        }

        // Lamp completes nothing after a space inside quotes.
        String command = line.on(Catalog.EVERY_SERVER).substring(1);
        String asked = command.substring(0, command.length() - word.length()) + word.split(" ", 2)[0];
        List<String> completions = new ArrayList<>();
        ChosenServers.during(line.servers(), () -> completions.addAll(context.lamp().autoCompleter()
                .complete(context.actor(), line.command().isEmpty() ? command + " " : asked)));

        if (line.command().contains(" ")) {
            return Suggestions.matching(word, completions);
        }

        // Lamp also offers what only one server takes.
        String servers = ChosenServers.joined(line.servers());
        completions.removeIf(name -> !Commands.PERMISSIONS.allowsSomewhere(viewer,
                Widgets.on("/catalog " + name, servers), catalog));

        if (!left.isEmpty()) {
            completions.addAll(Suggestions.matching(word, List.of(ChosenServers.AND)));
        }

        return completions;
    }

}
