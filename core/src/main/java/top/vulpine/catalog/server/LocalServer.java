package top.vulpine.catalog.server;

import top.vulpine.catalog.CatalogAction;
import top.vulpine.catalog.Errors;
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
import java.util.function.Consumer;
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
    private final Instant startedAt;
    private final Runnable changed;

    /**
     * @param startedAt when this server came up
     * @param changed   runs after every action
     */
    public LocalServer(Platform platform, Supplier<Config> configuration, TrackingStore tracking,
                       Library library, Updates updates, EnableCheck enableCheck, Installer installer,
                       Removals removals, Settings settings, History history, Instant startedAt,
                       Runnable changed) {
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
        this.startedAt = startedAt;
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
    public Instant startedAt() {
        return startedAt;
    }

    @Override
    public List<TrackedPlugin> applied() {
        return library.applied();
    }

    @Override
    public List<TrackedPlugin> notApplied() {
        return library.notApplied();
    }

    @Override
    public Map<String, String> autoUpdateFailures() {
        return updates.failures();
    }

    @Override
    public List<InstalledJar> untracked() {
        return library.untracked();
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
        changing(plugin, current -> {

            if (current.isPinned()) {
                throw new InstallException(current.displayName() + " is held at its current version.");
            }

            // Somebody else has just downloaded it.
            if (current.pendingRestart() && version.id().equals(current.stagedVersionId())
                    && platform.isStaged(Removals.stagedName(current))) {
                return;
            }

            installer.stage(current, version, by, as);
        });
    }

    @Override
    public boolean cancelUpdate(TrackedPlugin plugin, String by) {

        try {
            return tracking.change(() -> installer.cancel(installed(plugin), by));
        } catch (TrackingException e) {
            Logger.error(CatalogAction.TRACK, e.getMessage());
            return false;
        } finally {
            changed.run();
        }
    }

    @Override
    public void install(List<Installer.Pending> pending, String by) {
        installing(() -> installer.install(pending.stream().filter(this::isWanted).toList(), by));
    }

    @Override
    public TrashEntry uninstall(TrackedPlugin plugin, String by) {

        TrashBin.Result result = installing(() -> {

            TrackedPlugin current = installed(plugin);

            if (!removals.cancelStagedFor(current)) {
                Logger.warn(CatalogAction.UPDATE, "A downloaded update for " + current.displayName()
                        + " is still in the update folder and should be deleted by hand.");
            }

            return removals.uninstall(current, by);
        });
        return result == null ? null : result.entry();
    }

    @Override
    public boolean restore(TrashEntry entry, String by) {
        return installing(() -> {

            if (entry.projectId() != null && untracked(entry.projectId()) != null) {
                throw new InstallException(entry.displayName() + " is already installed.");
            }
            return removals.restore(entry, by);
        }) != null;
    }

    @Override
    public void discardTrashed(TrashEntry entry, String by) {
        changing(() -> removals.discard(entry, by));
    }

    @Override
    public int emptyTrash(String by) {

        try {
            return tracking.change(() -> removals.empty(by));
        } finally {
            changed.run();
        }
    }

    @Override
    public void setChannel(TrackedPlugin plugin, ReleaseChannel channel, String by) {
        changing(plugin, current -> settings.channel(current, channel, by));
        checkAgain();
    }

    @Override
    public void setAutoUpdate(TrackedPlugin plugin, boolean on, String by) {
        changing(plugin, current -> settings.autoUpdate(current, on, by));
    }

    @Override
    public void setSoak(TrackedPlugin plugin, int minutes, String by) {
        changing(plugin, current -> settings.soak(current, minutes, by));
    }

    @Override
    public void setHeld(TrackedPlugin plugin, boolean held, String by) {
        changing(plugin, current -> settings.held(current, held, by));

        if (!held) {
            checkAgain();
        }
    }

    @Override
    public void untrack(TrackedPlugin plugin, String by) {

        tracking.change(() -> {
            TrackedPlugin current = installed(plugin);

            // An untracked plugin keeps no staged build.
            if (current.pendingRestart()) {
                installer.cancel(current, by);
            }

            library.untrack(current, by);
            // The scan fills the untracked list.
            return library.index();
        });
        changed.run();
    }

    @Override
    public boolean track(InstalledJar jar, String by) {

        boolean tracked = tracking.change(() -> {

            if (!library.track(jar, by)) {
                return false;
            }

            library.index(by);
            return true;
        });

        changed.run();
        return tracked;
    }

    /**
     * Looks in the background for the updates a changed setting opens.
     */
    private void checkAgain() {

        platform.async(() -> {
            try {
                refreshUpdates();
            } catch (RuntimeException e) {
                Logger.debug(CatalogAction.UPDATE, "Could not check for updates: " + Errors.rootMessage(e));
            }
        });
    }

    /**
     * @return false for a dependency that is already installed
     * @throws InstallException if the plugin that was asked for is already installed
     */
    private boolean isWanted(Installer.Pending pending) {

        String projectId = pending.project().id();

        if (tracking.byProjectId(projectId) == null && untracked(projectId) == null) {
            return true;
        }

        if (pending.explicit()) {
            throw new InstallException(pending.project().title() + " is already installed.");
        }
        return false;
    }

    /**
     * @return the plugin as it is now
     * @throws InstallException if somebody else removed it in the meantime
     */
    private TrackedPlugin installed(TrackedPlugin plugin) {

        TrackedPlugin current = tracking.byProjectId(plugin.projectId());

        if (current == null) {
            throw new InstallException("It is not installed any more.");
        }
        return current;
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
     * Runs {@code work} like {@link #logging} as one change and reports it.
     */
    private void changing(Runnable work) {
        tracking.change(() -> {
            logging(work);
            return null;
        });
        changed.run();
    }

    private void changing(TrackedPlugin plugin, Consumer<TrackedPlugin> work) {
        changing(() -> work.accept(installed(plugin)));
    }

    /**
     * Runs {@code work} as one change, reports it and passes a {@link TrackingException} on as an
     * {@link InstallException}.
     */
    private <T> T installing(Supplier<T> work) {

        try {
            return tracking.change(work);
        } catch (TrackingException e) {
            throw new InstallException(e.getMessage(), e);
        } finally {
            changed.run();
        }
    }

}
