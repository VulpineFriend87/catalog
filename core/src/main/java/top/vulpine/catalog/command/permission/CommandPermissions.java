package top.vulpine.catalog.command.permission;

import net.kyori.adventure.text.Component;
import revxrsal.commands.annotation.Subcommand;
import top.vulpine.catalog.Catalog;
import top.vulpine.catalog.command.argument.ChosenServers;
import top.vulpine.catalog.command.navigation.ClickContext;
import top.vulpine.catalog.command.screen.widget.Widgets;
import top.vulpine.catalog.platform.Viewer;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * The {@link RequiresPermission} node of each command.
 */
public final class CommandPermissions {

    /** The nodes for other servers: {@code catalog.on.<server>.<command>}. */
    public static final String REMOTE = "on";

    /** Held by anyone with at least one {@code catalog.command.*} or {@code catalog.on.*} node. */
    public static final String ANY = "command";

    /** The start of a path that names a server. */
    private static final String ON = "on <server>";

    /** The start of a path for every server. */
    private static final String ON_EVERY = "on " + Catalog.EVERY_SERVER;

    /** The names the command answers to. */
    private final Set<String> roots;

    /** Node by subcommand path. The empty path is the command on its own. */
    private final Map<String, String> nodes;

    /** The subcommand paths that also exist after {@link #ON}. */
    private final Set<String> anyServer;

    /** The subcommand paths that also exist after {@link #ON_EVERY}. */
    private final Set<String> everyServer;

    /** The paths in {@link #nodes} that change the server they are about. */
    private final Set<String> acting;

    private CommandPermissions(Set<String> roots, Map<String, String> nodes, Set<String> anyServer,
                               Set<String> everyServer, Set<String> acting) {
        this.roots = Set.copyOf(roots);
        this.nodes = Map.copyOf(nodes);
        this.anyServer = Set.copyOf(anyServer);
        this.everyServer = Set.copyOf(everyServer);
        this.acting = Set.copyOf(acting);
    }

    /**
     * @param roots    the names the command answers to
     * @param commands the classes holding its subcommands
     * @return the permissions of every method on them that has a {@link RequiresPermission}
     */
    public static CommandPermissions of(List<String> roots, List<Class<?>> commands) {

        Set<String> names = new HashSet<>();

        for (String root : roots) {
            names.add(root.toLowerCase(Locale.ROOT));
        }

        Map<String, String> nodes = new HashMap<>();
        Set<String> anyServer = new HashSet<>();
        Set<String> everyServer = new HashSet<>();
        Set<String> acting = new HashSet<>();

        for (Class<?> type : commands) {
            for (Method method : type.getDeclaredMethods()) {

                RequiresPermission permission = method.getAnnotation(RequiresPermission.class);

                if (permission == null) {
                    continue;
                }

                Subcommand subcommand = method.getAnnotation(Subcommand.class);

                if (subcommand == null) {
                    nodes.put("", permission.value());
                    continue;
                }

                for (String path : subcommand.value()) {
                    if (path.startsWith(ON + " ")) {
                        anyServer.add(path.substring(ON.length() + 1));
                    } else if (path.startsWith(ON_EVERY + " ")) {
                        everyServer.add(path.substring(ON_EVERY.length() + 1));
                    } else if (!path.equals(ON_EVERY)) {
                        nodes.put(path.equals(ON) ? "on" : path, permission.value());

                        if (permission.acts()) {
                            acting.add(path);
                        }
                    }
                }
            }
        }

        return new CommandPermissions(names, nodes, anyServer, everyServer, acting);
    }

    /**
     * @param command a command line with or without the button wrapper
     * @return the node below {@code catalog} it needs, or null when it is not a Catalog command
     */
    public String nodeFor(String command) {
        String path = path(words(command));
        return path == null ? null : nodes.get(path);
    }

    /**
     * @return whether {@code /catalog on} can run the command on another server
     */
    public boolean runsOnAnyServer(String command) {
        String path = path(words(command));
        return path != null && anyServer.contains(path);
    }

    /**
     * @return whether the command changes the server it is about
     */
    public boolean acts(String command) {

        String[] words = words(command);
        String path = path(serverOf(words) == null ? words : inner(words));
        return path != null && acting.contains(path);
    }

    /**
     * @return the server or servers a command names after {@code on}, or null for none
     */
    public static String serverOf(String command) {
        return serverOf(words(command));
    }

    private static String serverOf(String[] words) {
        return words.length > 2 && words[1].equals("on")
                ? String.join(" ", Arrays.copyOfRange(words, 2, afterServers(words))) : null;
    }

    /**
     * Where the servers after {@code on} end.
     */
    private static int afterServers(String[] words) {

        int end = 3;

        while (end + 1 < words.length && words[end].equals(ChosenServers.AND)) {
            end += 2;
        }

        return end;
    }

    /**
     * The command inside {@code /catalog on <server>}.
     */
    private static String[] inner(String[] words) {
        return Stream.concat(Stream.of(words[0]), Arrays.stream(words).skip(afterServers(words)))
                .toArray(String[]::new);
    }

    /**
     * @return whether the viewer may run the command
     */
    public boolean allows(Viewer viewer, String command) {

        String[] words = words(command);
        String node = nodeFor(command);

        if (node == null || words.length == 1 || !words[1].equals("on")) {
            return node == null || allowsOn(viewer, null, node);
        }

        if (words.length == 2) {
            return viewer.hasAny(REMOTE);
        }

        // The servers themselves are checked by allowsSomewhere.
        if (ChosenServers.areSeveral(serverOf(words))) {
            return words.length == afterServers(words) || everyServer.contains(path(inner(words)));
        }

        if (words.length == 3) {
            return allowsOn(viewer, words[2], node);
        }

        String inner = String.join(" ", inner(words));
        return runsOnAnyServer(inner) && allowsOn(viewer, words[2], nodeFor(inner));
    }

    /**
     * @param command a command with or without {@code on}
     * @return whether the viewer may run it. One for every server takes the permission on one of them.
     * One for chosen servers takes it on each.
     */
    public boolean allowsSomewhere(Viewer viewer, String command, Catalog catalog) {

        String[] words = words(command);

        String servers = serverOf(words);

        if (!allows(viewer, command) || !ChosenServers.areSeveral(servers)) {
            return allows(viewer, command);
        }

        String node = words.length == afterServers(words) ? nodes.get("on") : nodes.get(path(inner(words)));
        List<String> chosen = ChosenServers.names(servers);
        Predicate<String> there = server -> allowsOn(viewer, catalog.elsewhere(server), node);
        return chosen.isEmpty() ? catalog.knownServers().stream().anyMatch(there)
                : chosen.stream().allMatch(there);
    }

    /**
     * @param server the server the command is about, or null for this one
     * @param node   the node on the command's {@link RequiresPermission}
     * @return whether the viewer may run the command there
     */
    public static boolean allowsOn(Viewer viewer, String server, String node) {

        if (server != null) {
            return node.equals(ANY) ? allowsAnyOn(viewer, server)
                    : viewer.has(REMOTE + "." + server + node.substring(ANY.length()));
        }

        return node.equals(ANY) ? viewer.hasAny(ANY) || viewer.hasAny(REMOTE) : viewer.has(node);
    }

    /**
     * @param server a server's name, or null for this one
     * @return whether the viewer may run at least one command there
     */
    public static boolean allowsAnyOn(Viewer viewer, String server) {
        return viewer.hasAny(server == null ? ANY : REMOTE + "." + server);
    }

    private static String[] words(String command) {
        return ClickContext.strip(command).trim().replaceFirst("^/", "").toLowerCase(Locale.ROOT)
                .split("\\s+");
    }

    /**
     * The longest subcommand a line starts with.
     *
     * @return its path, or null when it is not a Catalog command
     */
    private String path(String[] words) {

        if (!roots.contains(words[0])) {
            return null;
        }

        for (int end = words.length; end >= 1; end--) {

            String path = String.join(" ", Arrays.copyOfRange(words, 1, end));

            if (nodes.containsKey(path)) {
                return path;
            }
        }

        return null;
    }

    /**
     * A screen line as this viewer can use it.
     *
     * @param offered whether a button's command can run at all
     * @return the line, or null when it held only buttons the viewer cannot use
     */
    public Component shown(Viewer viewer, Component line, Predicate<String> offered) {

        Component permitted = Permitted.filter(line,
                command -> offered.test(command) && allows(viewer, command));

        if (Permitted.isBlank(permitted) && !Permitted.isBlank(line)) {
            return null;
        }

        return viewer.isPlayer() ? permitted : Widgets.typed(permitted);
    }

}
