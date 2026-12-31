package top.vulpine.catalog.command.argument;

import top.vulpine.catalog.platform.Viewer;

import java.util.function.Predicate;

/**
 * Who ran a command and the server it is about.
 *
 * <p>Always a command's first parameter. An annotation on it makes Lamp ask for the server in every
 * path.</p>
 *
 * @param server what follows {@code on}, or null for this server
 * @param allowed whether the viewer may run the command on a server or on this one for null
 */
public record Caller(Viewer viewer, String server, Predicate<String> allowed) {

    /**
     * @return whether the command is about several servers
     */
    public boolean several() {
        return ChosenServers.areSeveral(server);
    }
}
