package top.vulpine.catalog.command.permission;

import net.kyori.adventure.text.Component;
import revxrsal.commands.annotation.Subcommand;
import top.vulpine.catalog.command.navigation.ClickContext;
import top.vulpine.catalog.command.permission.RequiresPermission;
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

/**
 * The {@link RequiresPermission} node of each command.
 */
public final class CommandPermissions {

    /** Held by anyone with at least one {@code catalog.command.*} node. */
    public static final String ANY = "command";

    /** The start of a path that names a server. */
    private static final String ON = "on <server>";

    /** The names the command answers to. */
    private final Set<String> roots;

    /** Node by subcommand path. The empty path is the command on its own. */
    private final Map<String, String> nodes;

    /** The subcommand paths that also exist after {@link #ON}. */
    private final Set<String> anyServer;

    private CommandPermissions(Set<String> roots, Map<String, String> nodes, Set<String> anyServer) {
        this.roots = Set.copyOf(roots);
        this.nodes = Map.copyOf(nodes);
        this.anyServer = Set.copyOf(anyServer);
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
                    } else {
                        nodes.put(path.equals(ON) ? "on" : path, permission.value());
                    }
                }
            }
        }

        return new CommandPermissions(names, nodes, anyServer);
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
     * @return whether the viewer may run the command
     */
    public boolean allows(Viewer viewer, String command) {

        String[] words = words(command);

        // The command inside /catalog on <server>.
        if (words.length > 3 && words[1].equals("on")) {
            String inner = words[0] + " " + String.join(" ", Arrays.copyOfRange(words, 3, words.length));
            return runsOnAnyServer(inner) && allows(viewer, inner);
        }

        String node = nodeFor(command);
        return node == null || viewer.has(node);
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
     * @return the line, or null when it held only buttons the viewer cannot use
     */
    public Component shown(Viewer viewer, Component line) {

        Component permitted = Permitted.filter(line, command -> allows(viewer, command));

        if (Permitted.isBlank(permitted) && !Permitted.isBlank(line)) {
            return null;
        }

        return viewer.isPlayer() ? permitted : Widgets.typed(permitted);
    }

}
