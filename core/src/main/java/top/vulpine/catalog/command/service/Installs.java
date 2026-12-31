package top.vulpine.catalog.command.service;

import net.kyori.adventure.text.Component;
import top.vulpine.catalog.Errors;
import top.vulpine.catalog.command.navigation.Press;
import top.vulpine.catalog.command.navigation.Screen;
import top.vulpine.catalog.command.screen.Change;
import top.vulpine.catalog.command.screen.Outcomes;
import top.vulpine.catalog.command.screen.widget.Format;
import top.vulpine.catalog.command.screen.widget.Widgets;
import top.vulpine.catalog.history.Event;
import top.vulpine.catalog.install.DependencyResolver;
import top.vulpine.catalog.install.Installer;
import top.vulpine.catalog.jar.model.InstalledJar;
import top.vulpine.catalog.modrinth.Projects;
import top.vulpine.catalog.modrinth.model.ModrinthProject;
import top.vulpine.catalog.modrinth.model.ModrinthVersion;
import top.vulpine.catalog.modrinth.model.ReleaseChannel;
import top.vulpine.catalog.network.NetworkException;
import top.vulpine.catalog.platform.Viewer;
import top.vulpine.catalog.server.Server;
import top.vulpine.catalog.tracking.model.TrackedPlugin;
import top.vulpine.catalog.update.model.UpdateCandidate;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static top.vulpine.catalog.command.service.Chat.send;

/**
 * Install, update, switch and roll back.
 */
public final class Installs {

    /** The server's name, or null for this one. */
    private final String name;

    private final Server server;

    private final Projects projects;

    private final Confirmations confirmations;

    private final Lookup lookup;

    private final Screens screens;

    private final Redraw redraw;

    /**
     * @param name the server's name, or null for this one
     */
    public Installs(String name, Server server, Projects projects, Confirmations confirmations, Lookup lookup,
                    Screens screens, Redraw redraw) {
        this.name = name;
        this.server = server;
        this.projects = projects;
        this.confirmations = confirmations;
        this.lookup = lookup;
        this.screens = screens;
        this.redraw = redraw;
    }

    /**
     * Installs a plugin, or moves an installed one to another build.
     *
     * @param incompatible whether builds for other Minecraft versions are accepted
     * @param data         what the button carried, or null when the command was typed
     */
    public void runInstall(Viewer viewer, String query, String named, boolean incompatible,
                            String data) {

        ModrinthProject project = projects.project(query);

        if (project == null) {
            send(viewer, Outcomes.unknownPlugin(query));
            return;
        }

        TrackedPlugin tracked = server.plugin(project.id());
        InstalledJar untracked = tracked == null ? server.untracked(project.id()) : null;

        if (untracked != null) {
            send(viewer, Outcomes.installedUntracked(project.title(), untracked.fileName(), name));
            return;
        }

        if (tracked != null && named == null) {
            send(viewer, Outcomes.alreadyInstalled(tracked, name));
            return;
        }

        if (tracked != null && tracked.isPinned()) {
            send(viewer, Outcomes.stillHeld(tracked.displayName()));
            return;
        }

        ModrinthVersion version = lookup.build(project, named, incompatible);

        if (version == null) {
            send(viewer, named == null
                    ? Outcomes.noBuild(project.title())
                    : Outcomes.noVersion(project.title(), named));
            return;
        }

        String notFor = runsHere(version) ? null : server.target().gameVersion();

        ReleaseChannel follow = version.versionType() == null
                ? server.defaultChannel() : version.versionType();

        DependencyResolver.Resolution resolution = projects.dependenciesOf(version);
        String here = new Screen.ChangeScreen("install", project.slug(), version.id()).token();

        boolean asks = tracked != null || notFor != null || needsAnswer(resolution)
                || Press.redrawing(data, here);

        String command = Widgets.on("/catalog install " + project.slug() + " " + version.id()
                + (notFor != null ? " --incompatible" : ""), name);

        if (asks && !confirmations.confirmed(viewer, command, data)) {

            Change change = tracked == null ? Change.INSTALL
                    : isOlder(version, tracked) ? Change.ROLL_BACK : Change.SWITCH;

            screens.showChange(viewer, change, project, tracked, version, notFor, resolution, data, here,
                    command);
            return;
        }

        List<Installer.Pending> needed = Press.alone(data)
                ? List.of() : pendingFor(resolution.missing(), project);

        if (tracked != null) {

            if (!needed.isEmpty()) {
                server.install(needed, viewer.name());
            }

            boolean rollback = isOlder(version, tracked);

            server.setChannel(tracked, follow, viewer.name());
            server.stage(tracked, version, rollback ? Event.ROLLED_BACK : Event.SWITCHED,
                    viewer.name());

            List<Component> outcomes = new ArrayList<>();
            outcomes.add(Outcomes.staged(tracked.displayName(), version.versionNumber()));

            // Keeps the next check from downloading the newer build again.
            if (rollback && tracked.autoUpdate()) {
                server.setAutoUpdate(tracked, false, viewer.name());
                outcomes.add(Outcomes.autoUpdateTurnedOff(tracked.versionNumber(), Format.key(tracked), name));
            }

            redraw.then(viewer, data, outcomes);
            return;
        }

        List<Installer.Pending> pending = new ArrayList<>(needed);
        pending.add(new Installer.Pending(project, version, follow, true, null));
        server.install(pending, viewer.name());

        redraw.then(viewer, data, pending.size() == 1
                ? Outcomes.installed(project.title(), version.versionNumber())
                : Outcomes.installedWith(project.title(), version.versionNumber(),
                        needed.stream().map(one -> one.project().title()).toList()));
    }

    /**
     * Whether a build has missing requirements or conflicts.
     */
    private static boolean needsAnswer(DependencyResolver.Resolution resolution) {
        return !resolution.missing().isEmpty() || !resolution.conflicts().isEmpty();
    }

    /**
     * Whether a build declares the Minecraft version this server runs.
     */
    private boolean runsHere(ModrinthVersion version) {
        return version.gameVersions() != null && version.gameVersions().contains(server.target().gameVersion());
    }

    /**
     * Downloads the update for one plugin.
     *
     * @param data what the button carried, or null when the command was typed
     */
    public void runUpdate(Viewer viewer, TrackedPlugin tracked, String data) {

        UpdateCandidate candidate = candidateFor(tracked);

        if (candidate == null) {
            send(viewer, Outcomes.noUpdate(tracked.displayName()));
            return;
        }

        ModrinthProject project = projects.project(tracked.projectId());
        DependencyResolver.Resolution resolution = projects.dependenciesOf(candidate.version());

        // Asks when the new build has missing requirements.
        if (project != null) {

            String here = new Screen.ChangeScreen("update", project.slug(), null).token();
            String command = Widgets.on("/catalog update " + project.slug(), name);

            if ((needsAnswer(resolution) || Press.redrawing(data, here)) && !confirmations.confirmed(viewer,
                    command + " " + candidate.version().id(), data)) {

                screens.showChange(viewer, Change.UPDATE, project, tracked, candidate.version(), null,
                        resolution, data, here, command);
                return;
            }
        }

        if (!Press.alone(data) && !resolution.missing().isEmpty()) {
            server.install(pendingFor(resolution.missing(), project), viewer.name());
        }

        server.stage(candidate.plugin(), candidate.version(), Event.UPDATE_STAGED, viewer.name());

        redraw.then(viewer, data, Outcomes.staged(tracked.displayName(), candidate.to()));
    }

    /**
     * Downloads every open update.
     *
     * @param data what the button carried, or null when the command was typed
     */
    public void updateAll(Viewer viewer, String data) {

        Staged done = stageAll(viewer);

        if (done.count() == 0 && done.failures().isEmpty()) {
            send(viewer, Outcomes.upToDate());
            return;
        }

        List<Component> outcomes = new ArrayList<>();

        if (done.count() > 0) {
            outcomes.add(Outcomes.stagedAll(done.count()));
        }

        outcomes.addAll(done.failures());
        redraw.then(viewer, data, outcomes);
    }

    /**
     * What came of downloading every open update.
     *
     * @param count    how many were downloaded
     * @param failures why the others were not
     */
    record Staged(int count, List<Component> failures) {

        /**
         * @return the lines saying it next to the server's name
         */
        List<Component> lines() {

            List<Component> lines = new ArrayList<>();

            if (count > 0 || failures.isEmpty()) {
                lines.add(count > 0 ? Outcomes.downloaded(count) : Outcomes.upToDate());
            }

            lines.addAll(failures);
            return lines;
        }

    }

    /**
     * Downloads every open update without asking or drawing anything.
     *
     * @throws NetworkException if the server did not answer the first one
     */
    Staged stageAll(Viewer viewer) {

        server.refreshUpdates();

        int staged = 0;
        List<Component> failures = new ArrayList<>();

        for (UpdateCandidate candidate : server.updates().values()) {

            try {

                Component refused = stage(viewer, candidate);

                if (refused == null) {
                    staged++;
                } else {
                    failures.add(refused);
                }

            } catch (NetworkException e) {

                if (staged == 0 && failures.isEmpty()) {
                    throw e;
                }

                // The server would not answer the rest either.
                failures.add(Outcomes.failed(Errors.rootMessage(e)));
                break;
            } catch (Exception e) {
                // One failure does not stop the rest. Its reason is sent after the list.
                failures.add(Outcomes.stageFailed(candidate.plugin().displayName(), Errors.rootMessage(e)));
            }
        }

        return new Staged(staged, failures);
    }

    /**
     * Downloads the update for one plugin without asking.
     *
     * @return what happened
     */
    public Component stageUpdate(Viewer viewer, TrackedPlugin tracked) {

        UpdateCandidate candidate = candidateFor(tracked);

        if (candidate == null) {
            return Outcomes.noUpdate(tracked.displayName());
        }

        Component refused = stage(viewer, candidate);
        return refused != null ? refused : Outcomes.staged(tracked.displayName(), candidate.to());
    }

    /**
     * Downloads an update that has everything it requires.
     *
     * @return why it was not downloaded, or null when it was
     */
    private Component stage(Viewer viewer, UpdateCandidate candidate) {

        List<DependencyResolver.Requirement> missing = projects.missingFor(candidate.version());

        if (!missing.isEmpty()) {
            return Outcomes.needsDependencies(candidate.plugin().displayName(), missing.size());
        }

        server.stage(candidate.plugin(), candidate.version(), Event.UPDATE_STAGED, viewer.name());
        return null;
    }

    /**
     * What to install for each missing requirement.
     */
    private List<Installer.Pending> pendingFor(List<DependencyResolver.Requirement> missing,
                                                  ModrinthProject root) {

        Set<String> ids = new LinkedHashSet<>();

        for (DependencyResolver.Requirement requirement : missing) {
            ids.add(requirement.projectId());
        }

        Map<String, ModrinthProject> named = projects.byId(ids);
        List<Installer.Pending> pending = new ArrayList<>();

        for (DependencyResolver.Requirement requirement : missing) {

            ModrinthProject project = named.get(requirement.projectId());

            if (project == null || requirement.available() == null) {
                continue;
            }

            ReleaseChannel follow = requirement.available().versionType() == null
                    ? server.defaultChannel() : requirement.available().versionType();

            pending.add(new Installer.Pending(project, requirement.available(), follow, false,
                    root == null ? null : root.title()));
        }

        return pending;
    }

    /**
     * The update offered for a plugin. Checks again when the cache has none.
     */
    private UpdateCandidate candidateFor(TrackedPlugin tracked) {

        UpdateCandidate candidate = server.updates().get(tracked.projectId());

        if (candidate != null) {
            return candidate;
        }

        server.refreshUpdates();
        return server.updates().get(tracked.projectId());
    }

    /**
     * Whether a build is older than what is installed.
     */
    private static boolean isOlder(ModrinthVersion version, TrackedPlugin tracked) {

        return tracked.datePublished() != null && version.datePublished() != null
                && version.datePublished().isBefore(tracked.datePublished());
    }

}
