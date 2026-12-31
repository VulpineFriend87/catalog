package top.vulpine.catalog.install;

import top.vulpine.catalog.hash.Hashing;
import top.vulpine.catalog.history.Event;
import top.vulpine.catalog.history.History;
import top.vulpine.catalog.history.HistoryEntry;
import top.vulpine.catalog.modrinth.model.ModrinthProject;
import top.vulpine.catalog.modrinth.model.ModrinthVersion;
import top.vulpine.catalog.modrinth.model.ReleaseChannel;
import top.vulpine.catalog.platform.Platform;
import top.vulpine.catalog.tracking.TrackingException;
import top.vulpine.catalog.tracking.TrackingStore;
import top.vulpine.catalog.tracking.model.TrackedPlugin;
import top.vulpine.catalog.tracking.model.TrackingDefaults;
import top.vulpine.catalog.trash.Removals;
import top.vulpine.catalog.update.model.UpdateCandidate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Installs and stages builds.
 *
 * <p>Every method blocks, so none may be called on the server main thread.</p>
 */
public final class Installer {

    private final Platform platform;
    private final Downloader downloader;
    private final TrackingStore tracking;
    private final Removals removals;
    private final Supplier<TrackingDefaults> defaults;
    private final History history;

    public Installer(Platform platform, Downloader downloader, TrackingStore tracking,
                     Removals removals, Supplier<TrackingDefaults> defaults, History history) {
        this.platform = platform;
        this.downloader = downloader;
        this.tracking = tracking;
        this.removals = removals;
        this.defaults = defaults;
        this.history = history;
    }

    /**
     * Downloads an update and stages it for the next restart.
     *
     * @param candidate the update to stage
     * @param by        who asked, or null when Catalog decided on its own
     */
    public void stage(UpdateCandidate candidate, String by) throws TrackingException {
        stage(candidate.plugin(), candidate.version(), by, Event.UPDATE_STAGED);
    }

    /**
     * Downloads any build of an already-installed plugin and stages it for the next restart.
     *
     * @param plugin  the tracked plugin to replace
     * @param version the build to put in its place
     * @param by      who asked, or null when Catalog decided on its own
     * @param as      how it is recorded: an update, a switch or a rollback
     */
    public void stage(TrackedPlugin plugin, ModrinthVersion version, String by, Event as)
            throws TrackingException {

        HistoryEntry entry = HistoryEntry.staged(plugin, version, by, as);

        Path staged = downloader.fetch(version, Runtime.version().feature());

        // The downloader already writes it under the file name Modrinth publishes it as.
        String published = staged.getFileName().toString();

        try {

            // One staged build per plugin.
            if (plugin.pendingRestart() && !platform.cancelStaged(Removals.stagedName(plugin))) {
                throw new InstallException("Could not remove the build already downloaded for "
                        + plugin.displayName());
            }

            platform.applyAtRestart(staged, published);

        } finally {
            Downloader.discard(staged);
        }

        plugin.stagedAs(published);
        plugin.stagedVersionId(version.id());
        plugin.stagedVersionNumber(version.versionNumber());
        plugin.stagedPublished(version.datePublished());
        plugin.stagedBy(by);
        plugin.pendingRestart(true);
        tracking.save();

        history.add(entry);
    }

    /**
     * Cancels the staged build of a plugin.
     *
     * @param plugin the plugin whose staged build to cancel
     * @param by     who asked
     * @return false when the staged file could not be deleted. It then still applies.
     */
    public boolean cancel(TrackedPlugin plugin, String by) throws TrackingException {

        if (!platform.cancelStaged(Removals.stagedName(plugin))) {
            return false;
        }

        plugin.stagedAs(null);
        plugin.stagedVersionId(null);
        plugin.stagedVersionNumber(null);
        plugin.stagedPublished(null);
        plugin.stagedBy(null);
        plugin.pendingRestart(false);
        tracking.save();

        history.add(HistoryEntry.cancelled(plugin, by));
        return true;
    }

    /**
     * Downloads a plugin that is not installed and puts it in the plugins folder.
     *
     * @param project the project being installed
     * @param version the build to install
     * @param channel the channel this plugin should follow from now on
     * @param by      who asked
     * @return the new tracking record
     */
    public TrackedPlugin install(ModrinthProject project, ModrinthVersion version,
                                 ReleaseChannel channel, String by) throws TrackingException {
        return install(List.of(new Pending(project, version, channel, true, null)), by).get(0);
    }

    /**
     * Installs several builds atomically.
     *
     * @param pending what to install in the order to record it
     * @param by      who asked
     * @return the tracking records in the same order
     * @throws InstallException if any download or check fails. Nothing is written.
     */
    public List<TrackedPlugin> install(List<Pending> pending, String by) throws TrackingException {

        Map<Pending, Path> staged = new LinkedHashMap<>();

        try {

            for (Pending one : pending) {
                staged.put(one, downloader.fetch(one.version(), Runtime.version().feature()));
            }

            return install(staged, by);

        } finally {
            staged.values().forEach(Downloader::discard);
        }
    }

    private List<TrackedPlugin> install(Map<Pending, Path> staged, String by) throws TrackingException {

        TrackingDefaults configured = defaults.get();
        List<TrackedPlugin> installed = new ArrayList<>();

        for (Map.Entry<Pending, Path> entry : staged.entrySet()) {

            Pending one = entry.getKey();
            String hash = one.version().primaryFile().sha512();
            String fileName = entry.getValue().getFileName().toString();

            place(entry.getValue(), platform.pluginsFolder().resolve(fileName), hash);

            TrackedPlugin tracked = TrackedPlugin.of(one.version(), fileName, hash,
                    one.channel(), by);

            tracked.name(one.project().title());
            tracked.slug(one.project().slug());
            tracked.autoUpdate(configured.autoUpdate());
            tracked.explicit(one.explicit());
            tracked.pendingLoad(!removals.stillRunning(hash));

            tracking.put(tracked);
            installed.add(tracked);
        }

        tracking.save();

        for (Map.Entry<Pending, Path> entry : staged.entrySet()) {

            TrackedPlugin tracked = tracking.byProjectId(entry.getKey().project().id());

            if (tracked != null) {
                history.add(HistoryEntry.installed(tracked, by, entry.getKey().requiredBy()));
            }
        }

        return installed;
    }

    /**
     * A build about to be installed.
     *
     * @param explicit   false when it is only here because something else named it
     * @param requiredBy the root plugin whose install pulled this one in, or null when it was asked
     *                   for outright
     */
    public record Pending(ModrinthProject project, ModrinthVersion version, ReleaseChannel channel,
                          boolean explicit, String requiredBy) {
    }

    /**
     * Puts a downloaded build into the plugins folder.
     *
     * <p>A different build with the same file name is refused.</p>
     */
    private void place(Path staged, Path target, String sha512) {

        if (Files.exists(target)) {

            boolean sameBuild = sha512 != null && sha512.equalsIgnoreCase(hashOf(target));

            if (!sameBuild || !removals.claimPendingDelete(target)) {
                throw new InstallException(target.getFileName()
                        + " already exists in the plugins folder.");
            }

            return;
        }

        try {
            Files.move(staged, target);
        } catch (IOException e) {
            throw new InstallException("Could not write " + target.getFileName() + ": "
                    + e.getMessage(), e);
        }
    }

    static String hashOf(Path jar) {

        try {
            return Files.isRegularFile(jar) ? Hashing.sha512(jar) : null;
        } catch (IOException e) {
            return null;
        }
    }

}
