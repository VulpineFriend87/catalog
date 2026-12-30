package top.vulpine.catalog.command.service;

import net.kyori.adventure.text.Component;
import top.vulpine.catalog.Errors;
import top.vulpine.catalog.command.navigation.Press;
import top.vulpine.catalog.command.navigation.Screen;
import top.vulpine.catalog.command.screen.Change;
import top.vulpine.catalog.command.screen.Outcomes;
import top.vulpine.catalog.command.screen.widget.Format;
import top.vulpine.catalog.history.Event;
import top.vulpine.catalog.install.DependencyResolver;
import top.vulpine.catalog.install.Installer;
import top.vulpine.catalog.jar.model.InstalledJar;
import top.vulpine.catalog.modrinth.Projects;
import top.vulpine.catalog.modrinth.model.ModrinthProject;
import top.vulpine.catalog.modrinth.model.ModrinthVersion;
import top.vulpine.catalog.modrinth.model.ReleaseChannel;
import top.vulpine.catalog.platform.Viewer;
import top.vulpine.catalog.server.Server;
import top.vulpine.catalog.tracking.model.TrackedPlugin;
import top.vulpine.catalog.update.model.UpdateCandidate;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static top.vulpine.catalog.command.service.Chat.send;

/**
 * Install, update, switch and roll back.
 */
public final class Installs {

    private final Server server;

    private final Projects projects;

    private final Chat chat;

    private final Confirmations confirmations;

    private final Lookup lookup;

    private final Screens screens;

    private final Redraw redraw;

    public Installs(Server server, Projects projects, Chat chat, Confirmations confirmations, Lookup lookup,
                    Screens screens, Redraw redraw) {
        this.server = server;
        this.projects = projects;
        this.chat = chat;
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

        try {

            ModrinthProject project = projects.project(query);

            if (project == null) {
                send(viewer, Outcomes.unknownPlugin(query));
                return;
            }

            TrackedPlugin tracked = server.plugin(project.id());
            InstalledJar untracked = tracked == null ? server.untracked(project.id()) : null;

            if (untracked != null) {
                send(viewer, Outcomes.installedUntracked(project.title(), untracked.fileName()));
                return;
            }

            if (tracked != null && named == null) {
                send(viewer, Outcomes.alreadyInstalled(tracked));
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

            if (asks && !confirmations.confirmed(viewer, "install:" + project.id() + ":" + version.id(), data)) {

                Change change = tracked == null ? Change.INSTALL
                        : isOlder(version, tracked) ? Change.ROLL_BACK : Change.SWITCH;

                screens.showChange(viewer, change, project, tracked, version, notFor, resolution, data, here,
                        "/catalog install " + project.slug() + " " + version.id()
                                + (notFor != null ? " --incompatible" : ""));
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

                redraw.screen(viewer, Press.screenOf(data));
                send(viewer, Outcomes.staged(tracked.displayName(), version.versionNumber()));

                // Keeps the next check from downloading the newer build again.
                if (rollback && tracked.autoUpdate()) {
                    server.setAutoUpdate(tracked, false, viewer.name());
                    send(viewer, Outcomes.autoUpdateTurnedOff(tracked.versionNumber(), Format.key(tracked)));
                }

                return;
            }

            List<Installer.Pending> pending = new ArrayList<>(needed);
            pending.add(new Installer.Pending(project, version, follow, true, null));
            server.install(pending, viewer.name());

            redraw.screen(viewer, Press.screenOf(data));
            send(viewer, pending.size() == 1
                    ? Outcomes.installed(project.title(), version.versionNumber())
                    : Outcomes.installedWith(project.title(), version.versionNumber(),
                            needed.stream().map(one -> one.project().title()).toList()));

        } catch (Exception e) {
            send(viewer, Outcomes.failed(Errors.rootMessage(e)));
        }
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

        try {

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

                if ((needsAnswer(resolution) || Press.redrawing(data, here)) && !confirmations.confirmed(viewer,
                        "update:" + project.id() + ":" + candidate.version().id(), data)) {

                    screens.showChange(viewer, Change.UPDATE, project, tracked, candidate.version(), null,
                            resolution, data, here,
                            "/catalog update " + project.slug());
                    return;
                }
            }

            if (!Press.alone(data) && !resolution.missing().isEmpty()) {
                server.install(pendingFor(resolution.missing(), project), viewer.name());
            }

            server.stage(candidate.plugin(), candidate.version(), Event.UPDATE_STAGED, viewer.name());

            redraw.screen(viewer, Press.screenOf(data));
            send(viewer, Outcomes.staged(tracked.displayName(), candidate.to()));

        } catch (Exception e) {
            send(viewer, Outcomes.failed(Errors.rootMessage(e)));
        }
    }

    public void updateAll(Viewer viewer, String data) {

        chat.runAsync(viewer, () -> {

            try {

                server.refreshUpdates();
                Collection<UpdateCandidate> candidates = server.updates().values();

                if (candidates.isEmpty()) {
                    send(viewer, Outcomes.upToDate());
                    return;
                }

                int staged = 0;
                List<Component> failures = new ArrayList<>();

                for (UpdateCandidate candidate : candidates) {

                    try {

                        List<DependencyResolver.Requirement> missing =
                                projects.missingFor(candidate.version());

                        if (!missing.isEmpty()) {
                            failures.add(Outcomes.needsDependencies(
                                    candidate.plugin().displayName(), missing.size()));
                            continue;
                        }

                        server.stage(candidate.plugin(), candidate.version(), Event.UPDATE_STAGED, viewer.name());
                        staged++;
                    } catch (Exception e) {
                        // One failure does not stop the rest. Its reason is sent after the list.
                        failures.add(Outcomes.stageFailed(candidate.plugin().displayName(),
                                Errors.rootMessage(e)));
                    }
                }

                redraw.screen(viewer, Press.screenOf(data));

                if (staged > 0) {
                    send(viewer, Outcomes.stagedAll(staged));
                }

                for (Component failure : failures) {
                    send(viewer, failure);
                }

            } catch (Exception e) {
                send(viewer, Outcomes.failed(Errors.rootMessage(e)));
            }
        });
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
