package top.vulpine.catalog.command.argument;

import top.vulpine.catalog.Catalog;

import java.util.Collection;
import java.util.List;

/**
 * What a command names after {@code on} when it is about several servers: {@link Catalog#EVERY_SERVER}
 * or {@code folia and paper}.
 *
 * <p>The paths for every server also run the commands for chosen ones.</p>
 */
public final class ChosenServers {

    /** The word between two servers. */
    public static final String AND = "and";

    /** What goes between two names. */
    public static final String BETWEEN = " " + AND + " ";

    /** Lamp runs and completes a command on the thread that asks. */
    private static final ThreadLocal<String> CURRENT = ThreadLocal.withInitial(() -> Catalog.EVERY_SERVER);

    private ChosenServers() {
    }

    /**
     * @param servers what follows {@code on}, or null for this server
     */
    public static boolean areSeveral(String servers) {
        return Catalog.EVERY_SERVER.equals(servers) || servers != null && servers.contains(BETWEEN);
    }

    /**
     * @return the names of the chosen servers or none for every server
     */
    public static List<String> names(String servers) {
        return servers.equals(Catalog.EVERY_SERVER) ? List.of() : List.of(servers.split(BETWEEN));
    }

    /**
     * @return whether the server is one of them
     */
    public static boolean include(String servers, String name) {
        return servers.equals(Catalog.EVERY_SERVER) || names(servers).contains(name);
    }

    public static String joined(Collection<String> names) {
        return String.join(BETWEEN, names);
    }

    /**
     * @return the servers as a screen names them
     */
    public static String shown(String servers) {
        return servers.equals(Catalog.EVERY_SERVER) ? "all servers" : servers.replace(BETWEEN, ", ");
    }

    /**
     * Makes the paths for every server cover the chosen ones while the work runs.
     */
    public static void during(Collection<String> names, Runnable work) {

        CURRENT.set(joined(names));

        try {
            work.run();
        } finally {
            CURRENT.remove();
        }
    }

    /**
     * @return the servers a path for every server covers now
     */
    static String current() {
        return CURRENT.get();
    }

}
