package top.vulpine.catalog.paper;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.tree.CommandNode;
import top.vulpine.catalog.Catalog;
import top.vulpine.catalog.command.argument.ChosenServers;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What a player can type after {@code /catalog on} as fixed words.
 *
 * <p>{@code and} is followed by the servers not named yet. A line's servers lead to the same words in
 * any order.</p>
 */
final class ServerWords<S> {

    /** How many server names the tree holds at most. */
    private static final int LIMIT = 1024;

    private static final String LIST = "list";

    private final List<String> servers;

    private final CommandNode<S> single;

    private final CommandNode<S> every;

    /** The commands the player may run on each server. */
    private final Map<String, Set<String>> allowed = new HashMap<>();

    /** The {@code and} after each set of servers. */
    private final Map<Set<String>, CommandNode<S>> ands = new HashMap<>();

    /** What follows each set of servers. */
    private final Map<Set<String>, CommandNode<S>> after = new HashMap<>();

    /** How many servers of a line are left out after {@code and}. */
    private final int remembered;

    private final BiPredicate<String, String> permitted;

    /**
     * @param single    the node whose children one server takes
     * @param every     the node whose children several servers take, or null
     * @param permitted whether the player may run a command on a server
     */
    ServerWords(List<String> servers, CommandNode<S> single, CommandNode<S> every,
                BiPredicate<String, String> permitted) {

        this.single = single;
        this.every = every;
        this.permitted = permitted;

        for (String server : servers) {

            Set<String> commands = Stream.concat(Stream.of(LIST),
                            single.getChildren().stream().map(CommandNode::getName))
                    .filter(command -> !command.equals(ChosenServers.AND) && permitted.test(server, command))
                    .collect(Collectors.toSet());

            if (!commands.isEmpty()) {
                allowed.put(server, commands);
            }
        }

        this.servers = servers.stream().filter(allowed::containsKey).toList();
        this.remembered = remembered(this.servers.size());
    }

    /**
     * How many servers of a line the tree can tell apart within {@link #LIMIT}.
     */
    static int remembered(int servers) {

        long sets = 1;
        long words = 0;

        for (int named = 1; named <= servers; named++) {

            sets = sets * (servers - named + 1) / named;
            words += sets * named;

            if (words > LIMIT) {
                return Math.max(named - 2, 0);
            }
        }

        return servers;
    }

    void addTo(CommandNode<S> on) {

        for (String server : servers) {

            CommandNode<S> word = new ServerWord<>(server, listed(single, Set.of(server)), null);
            addCommands(word, single, Set.of(server));
            addAnd(word, remembered == 0 ? Set.of() : Set.of(server));
            on.addChild(word);
        }

        if (every == null) {
            return;
        }

        CommandNode<S> all = new ServerWord<>(Catalog.EVERY_SERVER,
                permitted.test(Catalog.EVERY_SERVER, LIST) ? every.getCommand() : null, null);

        every.getChildren().stream()
                .filter(command -> permitted.test(Catalog.EVERY_SERVER, command.getName()))
                .forEach(all::addChild);

        if (all.getCommand() != null || !all.getChildren().isEmpty()) {
            on.addChild(all);
        }
    }

    /**
     * Adds the {@code and} after some servers. Without another server to name it is left out.
     */
    private void addAnd(CommandNode<S> word, Set<String> named) {

        List<String> next = servers.stream().filter(server -> follows(named, server)).toList();

        if (next.isEmpty()) {
            return;
        }

        CommandNode<S> and = ands.get(named);

        if (and == null) {

            and = new ServerWord<>(ChosenServers.AND, null, null);
            ands.put(named, and);

            for (String server : next) {

                Set<String> now = with(named, server);
                and.addChild(new ServerWord<>(server, listed(every, now),
                        after(named.size() < remembered ? now : named)));
            }
        }

        word.addChild(and);
    }

    /**
     * @return whether the server is another one that shares a command with those already named
     */
    private boolean follows(Set<String> named, String server) {
        return every != null && !named.contains(server)
                && every.getChildren().stream().anyMatch(command -> takes(with(named, server), command));
    }

    private static Set<String> with(Set<String> named, String server) {
        Set<String> now = new HashSet<>(named);
        now.add(server);
        return now;
    }

    /**
     * What follows several servers.
     */
    private CommandNode<S> after(Set<String> named) {

        CommandNode<S> known = after.get(named);

        if (known != null) {
            return known;
        }

        CommandNode<S> words = new ServerWord<>("servers", null, null);
        after.put(named, words);

        addCommands(words, every, named);
        addAnd(words, named);

        return words;
    }

    private void addCommands(CommandNode<S> word, CommandNode<S> node, Set<String> named) {
        node.getChildren().stream().filter(command -> takes(named, command)).forEach(word::addChild);
    }

    /**
     * @return what runs the list the servers show without a command, or null when it is not permitted
     */
    private Command<S> listed(CommandNode<S> node, Set<String> named) {
        return named.stream().allMatch(name -> allowed.get(name).contains(LIST)) ? node.getCommand() : null;
    }

    private boolean takes(Set<String> named, CommandNode<S> command) {
        return named.stream().allMatch(name -> allowed.get(name).contains(command.getName()));
    }

}
