package top.vulpine.catalog.server;

import top.vulpine.catalog.history.Event;
import top.vulpine.catalog.install.InstallException;
import top.vulpine.catalog.install.Installer;
import top.vulpine.catalog.jar.model.InstalledJar;
import top.vulpine.catalog.modrinth.model.ModrinthVersion;
import top.vulpine.catalog.modrinth.model.ReleaseChannel;
import top.vulpine.catalog.tracking.model.TrackedPlugin;
import top.vulpine.catalog.trash.TrashBin;
import top.vulpine.catalog.trash.model.TrashEntry;

import java.util.List;

/**
 * A server commands work on.
 *
 * <p>Every action takes who asked for it as {@code by}. Actions block, so they must be called off
 * the main thread.</p>
 */
public interface Server extends ServerState {

    /**
     * Asks Modrinth what is out of date.
     */
    void refreshUpdates();

    /**
     * Downloads a build of an installed plugin and applies it at the next restart.
     *
     * @param as how it is recorded: an update, a switch or a rollback
     */
    void stage(TrackedPlugin plugin, ModrinthVersion version, Event as, String by);

    /**
     * Cancels the staged build of a plugin.
     *
     * @return false when the staged file could not be deleted
     */
    boolean cancelUpdate(TrackedPlugin plugin, String by);

    /**
     * Installs several builds atomically.
     *
     * @param pending what to install in the order to record it
     * @throws InstallException if any download or check fails. Nothing is written.
     */
    void install(List<Installer.Pending> pending, String by);

    /**
     * Moves a plugin's jar to the trash and stops tracking it.
     *
     * @return what was binned, or null if there was no file to bin
     */
    TrashBin.Result uninstall(TrackedPlugin plugin, String by);

    /**
     * Restores a removed plugin and tracks it again.
     *
     * @return the plugin Catalog is tracking again, or null if it was never tracked
     * @throws InstallException if the jar is gone, or something already occupies its file name
     */
    TrackedPlugin restore(TrashEntry entry, String by);

    /**
     * Deletes one removal permanently.
     */
    void discardTrashed(TrashEntry entry, String by);

    /**
     * Deletes every removal permanently.
     *
     * @return how many were deleted
     */
    int emptyTrash(String by);

    void setChannel(TrackedPlugin plugin, ReleaseChannel channel, String by);

    void setAutoUpdate(TrackedPlugin plugin, boolean on, String by);

    /**
     * @param minutes the window, or {@link TrackedPlugin#INHERIT_SOAK} for the default
     */
    void setSoak(TrackedPlugin plugin, int minutes, String by);

    void setHeld(TrackedPlugin plugin, boolean held, String by);

    /**
     * Stops managing a plugin.
     */
    void untrack(TrackedPlugin plugin, String by);

    /**
     * Tracks a jar again and rescans the plugins folder.
     *
     * @return true if it was ignored and now is not
     */
    boolean track(InstalledJar jar, String by);

}
