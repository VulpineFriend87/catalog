package top.vulpine.catalog.server;

import top.vulpine.catalog.history.HistoryEntry;
import top.vulpine.catalog.jar.model.InstalledJar;
import top.vulpine.catalog.modrinth.model.ReleaseChannel;
import top.vulpine.catalog.tracking.EnableCheck;
import top.vulpine.catalog.tracking.model.TrackedPlugin;
import top.vulpine.catalog.trash.model.TrashEntry;
import top.vulpine.catalog.update.model.ServerTarget;
import top.vulpine.catalog.update.model.UpdateCandidate;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * What a server holds. Every screen draws from this.
 */
public interface ServerState {

    /**
     * @return the platform, Minecraft version and Java version
     */
    ServerTarget target();

    /**
     * @return the file name of the server's own Catalog jar
     */
    String ownFileName();

    /**
     * @return every managed plugin
     */
    List<TrackedPlugin> plugins();

    /**
     * @return the open updates by project id
     */
    Map<String, UpdateCandidate> updates();

    /**
     * @return when Modrinth was last asked for updates, or null if it never was
     */
    Instant checkedAt();

    /**
     * @return why the last check could not reach Modrinth, or null when it did
     */
    String unreachable();

    /**
     * @return the plugins the server did not enable
     */
    List<EnableCheck.Failure> failures();

    /**
     * @return when the server came up
     */
    Instant startedAt();

    /**
     * @return the updates applied since the server came up
     */
    List<TrackedPlugin> applied();

    /**
     * @return the downloaded builds the last start did not take
     */
    List<TrackedPlugin> notApplied();

    /**
     * @return why each automatic update failed by project id
     */
    Map<String, String> autoUpdateFailures();

    /**
     * @return the jars Catalog could manage but does not
     */
    List<InstalledJar> untracked();

    /**
     * @return what Catalog did. Newest first.
     */
    List<HistoryEntry> history();

    /**
     * @return what was removed and can still be restored. Newest first.
     */
    List<TrashEntry> trash();

    /**
     * @return the channel a new plugin follows
     */
    ReleaseChannel defaultChannel();

    /**
     * @return the soak window a plugin without its own uses
     */
    int defaultSoakMinutes();

    /**
     * @return how many days a removal stays in the trash
     */
    int trashRetentionDays();

    /**
     * @return the managed plugin of a Modrinth project, or null
     */
    default TrackedPlugin plugin(String projectId) {

        for (TrackedPlugin plugin : plugins()) {
            if (plugin.projectId().equals(projectId)) {
                return plugin;
            }
        }

        return null;
    }

    /**
     * @param projectId a Modrinth project
     * @return its jar when it is there but untracked, or null
     */
    default InstalledJar untracked(String projectId) {

        for (InstalledJar jar : untracked()) {
            if (projectId.equals(jar.projectId())) {
                return jar;
            }
        }

        return null;
    }

    /**
     * Asks Modrinth what is out of date. Does nothing for a server read from the network.
     */
    default void refreshUpdates() {
    }

    /**
     * @return true if this plugin is the server's own Catalog
     */
    default boolean isSelf(TrackedPlugin plugin) {
        return plugin != null && ownFileName().equals(plugin.fileName());
    }

}
