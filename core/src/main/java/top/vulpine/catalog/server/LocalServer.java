package top.vulpine.catalog.server;

import top.vulpine.catalog.CatalogAction;
import top.vulpine.catalog.config.Config;
import top.vulpine.catalog.history.Event;
import top.vulpine.catalog.history.History;
import top.vulpine.catalog.history.HistoryEntry;
import top.vulpine.catalog.install.InstallException;
import top.vulpine.catalog.install.Installer;
import top.vulpine.catalog.jar.model.InstalledJar;
import top.vulpine.catalog.modrinth.model.ModrinthVersion;
import top.vulpine.catalog.modrinth.model.ReleaseChannel;
import top.vulpine.catalog.platform.Platform;
import top.vulpine.catalog.tracking.EnableCheck;
import top.vulpine.catalog.tracking.Library;
import top.vulpine.catalog.tracking.Settings;
import top.vulpine.catalog.tracking.TrackingException;
import top.vulpine.catalog.tracking.TrackingStore;
import top.vulpine.catalog.tracking.model.TrackedPlugin;
import top.vulpine.catalog.trash.Removals;
import top.vulpine.catalog.trash.TrashBin;
import top.vulpine.catalog.trash.model.TrashEntry;
import top.vulpine.catalog.update.Updates;
import top.vulpine.catalog.update.model.ServerTarget;
import top.vulpine.catalog.update.model.UpdateCandidate;
import top.vulpine.commons.log.Logger;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The server Catalog runs on.
 */
public final class LocalServer implements Server {

    private final Platform platform;
    private final Supplier<Config> configuration;
    private final TrackingStore tracking;
    private final Library library;
    private final Updates updates;
    private final EnableCheck enableCheck;
    private final Installer installer;
    private final Removals removals;
    private final Settings settings;
    private final History history;
    private final Runnable changed;

    /**
     * @param changed runs after every action
     */
    public LocalServer(Platform platform, Supplier<Config> configuration, TrackingStore tracking,
                       Library library, Updates updates, EnableCheck enableCheck, Installer installer,
                       Removals removals, Settings settings, History history, Runnable changed) {
        this.platform = platform;
        this.configuration = configuration;
        this.tracking = tracking;
        this.library = library;
        this.updates = updates;
        this.enableCheck = enableCheck;
        this.installer = installer;
        this.removals = removals;
        this.settings = settings;
        this.history = history;
        this.changed = changed;
    }

    // State

    @Override
    public ServerTarget target() {
        return platform.target();
    }

    @Override
    public String ownFileName() {
        return platform.ownFileName();
    }

    @Override
    public List<TrackedPlugin> plugins() {
        noticeLoaded();
        return tracking.all();
    }

    @Override
    public Map<String, UpdateCandidate> updates() {
        noticeLoaded();
        return updates.byProject();
    }

    @Override
    public Instant checkedAt() {
        return updates.checkedAt();
    }

    @Override
    public String unreachable() {
        return updates.unreachable();
    }

    @Override
    public List<EnableCheck.Failure> failures() {
        return enableCheck.failures();
    }

    @Override
    public List<InstalledJar> untracked() {
        return library.untracked();
    }

    @Override
    public InstalledJar untracked(String projectId) {
        return library.untrackedJar(projectId);
    }

    @Override
    public List<HistoryEntry> history() {
        return history.all();
    }

    @Override
    public List<TrashEntry> trash() {
        return removals.list();
    }

    @Override
    public ReleaseChannel defaultChannel() {
        return configuration.get().tracking.defaults.channel;
    }

    @Override
    public int defaultSoakMinutes() {
        return settings.defaultSoakMinutes();
    }

    @Override
    public int trashRetentionDays() {
        return configuration.get().trash.retentionDays;
    }

    /**
     * Clears {@code pendingLoad} on fresh installs that are already enabled.
     */
    private void noticeLoaded() {
        logging(library::noticeLoaded);
    }

    // Actions

    @Override
    public void refreshUpdates() {

        try {
            logging(updates::refresh);
        } finally {
            changed.run();
        }
    }

    @Override
    public void stage(TrackedPlugin plugin, ModrinthVersion version, Event as, String by) {
        changing(() -> installer.stage(plugin, version, by, as));
    }

    @Override
    public boolean cancelUpdate(TrackedPlugin plugin, String by) {

        try {
            return installer.cancel(plugin, by);
        } catch (TrackingException e) {
            Logger.error(CatalogAction.TRACK, e.getMessage());
            return false;
        } finally {
            changed.run();
        }
    }

    @Override
    public void install(List<Installer.Pending> pending, String by) {
        installing(() -> installer.install(pending, by));
    }

    @Override
    public TrashBin.Result uninstall(TrackedPlugin plugin, String by) {

        if (!removals.cancelStagedFor(plugin)) {
            Logger.warn(CatalogAction.UPDATE, "A downloaded update for " + plugin.displayName()
                    + " is still in the update folder and should be deleted by hand.");
        }

        return installing(() -> removals.uninstall(plugin, by));
    }

    @Override
    public TrackedPlugin restore(TrashEntry entry, String by) {
        return installing(() -> removals.restore(entry, by));
    }

    @Override
    public void discardTrashed(TrashEntry entry, String by) {
        changing(() -> removals.discard(entry, by));
    }

    @Override
    public int emptyTrash(String by) {

        try {
            return removals.empty(by);
        } finally {
            changed.run();
        }
    }

    @Override
    public void setChannel(TrackedPlugin plugin, ReleaseChannel channel, String by) {
        changing(() -> settings.channel(plugin, channel, by));
    }

    @Override
    public void setAutoUpdate(TrackedPlugin plugin, boolean on, String by) {
        changing(() -> settings.autoUpdate(plugin, on, by));
    }

    @Override
    public void setSoak(TrackedPlugin plugin, int minutes, String by) {
        changing(() -> settings.soak(plugin, minutes, by));
    }

    @Override
    public void setHeld(TrackedPlugin plugin, boolean held, String by) {
        changing(() -> settings.held(plugin, held, by));
    }

    @Override
    public void untrack(TrackedPlugin plugin, String by) {

        library.untrack(plugin, by);

        // The scan fills the untracked list.
        library.index();
        changed.run();
    }

    @Override
    public boolean track(InstalledJar jar, String by) {

        if (!library.track(jar, by)) {
            return false;
        }

        library.index(by);
        changed.run();
        return true;
    }

    /**
     * Runs {@code work} and logs the {@link TrackingException} it throws.
     */
    private static void logging(Runnable work) {

        try {
            work.run();
        } catch (TrackingException e) {
            Logger.error(CatalogAction.TRACK, e.getMessage());
        }
    }

    /**
     * Runs {@code work} like {@link #logging} and reports the change.
     */
    private void changing(Runnable work) {
        logging(work);
        changed.run();
    }

    /**
     * Runs {@code work}, reports the change and passes a {@link TrackingException} on as an
     * {@link InstallException}.
     */
    private <T> T installing(Supplier<T> work) {

        try {
            return work.get();
        } catch (TrackingException e) {
            throw new InstallException(e.getMessage(), e);
        } finally {
            changed.run();
        }
    }

}
