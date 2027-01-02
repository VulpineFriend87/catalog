package top.vulpine.catalog.server;

import com.google.gson.JsonElement;
import top.vulpine.catalog.install.InstallException;
import top.vulpine.catalog.install.Installer;
import top.vulpine.catalog.jar.model.InstalledJar;
import top.vulpine.catalog.json.Json;
import top.vulpine.catalog.modrinth.model.ModrinthProject;
import top.vulpine.catalog.modrinth.model.ModrinthVersion;
import top.vulpine.catalog.tracking.model.TrackedPlugin;
import top.vulpine.catalog.trash.model.TrashEntry;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Runs the {@link Action}s other servers send.
 *
 * <p>An action names plugins, builds and removals by id. They are looked up here again.</p>
 */
public final class Actions {

    private final Server server;

    private final Function<String, ModrinthVersion> versions;

    private final Function<String, ModrinthProject> projects;

    /**
     * @param server   where they run
     * @param versions finds a build by its id
     * @param projects finds a project by its id
     */
    public Actions(Server server, Function<String, ModrinthVersion> versions,
                   Function<String, ModrinthProject> projects) {
        this.server = server;
        this.versions = versions;
        this.projects = projects;
    }

    /**
     * Blocks, so it must be called off the main thread.
     *
     * @return what the method of {@link Server} returned as JSON
     * @throws InstallException if it cannot be done
     */
    public JsonElement run(Action action) {

        if (action.kind() == null) {
            throw new InstallException("The Catalog there is too old for this");
        }

        String by = action.by();

        Object result = switch (action.kind()) {
            case REFRESH_UPDATES -> done(server::refreshUpdates);
            case STAGE -> done(() -> stage(action));
            case CANCEL_UPDATE -> server.cancelUpdate(plugin(action.projectId()), by);
            case INSTALL -> done(() -> install(action));
            case UNINSTALL -> uninstall(action);
            case RESTORE -> server.restore(trashed(action), by);
            case DISCARD_TRASHED -> done(() -> server.discardTrashed(trashed(action), by));
            case EMPTY_TRASH -> server.emptyTrash(by);
            case SET_CHANNEL -> done(() -> server.setChannel(plugin(action.projectId()), action.channel(), by));
            case SET_AUTO_UPDATE -> done(() -> server.setAutoUpdate(plugin(action.projectId()), action.on(), by));
            case SET_SOAK -> done(() -> server.setSoak(plugin(action.projectId()), action.minutes(), by));
            case SET_HELD -> done(() -> server.setHeld(plugin(action.projectId()), action.on(), by));
            case UNTRACK -> done(() -> server.untrack(plugin(action.projectId()), by));
            case TRACK -> track(action);
        };

        return Json.compact().toJsonTree(result);
    }

    private static Object done(Runnable work) {
        work.run();
        return null;
    }

    private void stage(Action action) {

        ModrinthVersion version = versions.apply(action.versionId());
        server.stage(plugin(version.projectId()), version, action.as(), action.by());
    }

    private void install(Action action) {

        List<Installer.Pending> pending = new ArrayList<>();

        for (Action.Build build : action.builds()) {

            ModrinthVersion version = versions.apply(build.versionId());
            ModrinthProject project = projects.apply(version.projectId());

            if (server.plugin(project.id()) != null) {
                throw new InstallException(project.title() + " is already installed.");
            }

            pending.add(new Installer.Pending(project, version, build.channel(), build.explicit(),
                    build.requiredBy()));
        }

        server.install(pending, action.by());
    }

    private TrashEntry uninstall(Action action) {

        TrackedPlugin plugin = plugin(action.projectId());

        if (server.isSelf(plugin)) {
            throw new InstallException(plugin.displayName() + " cannot remove itself.");
        }

        return server.uninstall(plugin, action.by());
    }

    private boolean track(Action action) {

        for (InstalledJar jar : server.untracked()) {
            if (jar.fileName().equals(action.fileName())) {
                return server.track(jar, action.by());
            }
        }

        return false;
    }

    private TrackedPlugin plugin(String projectId) {

        TrackedPlugin plugin = server.plugin(projectId);

        if (plugin == null) {
            throw new InstallException("It is not installed any more.");
        }

        return plugin;
    }

    private TrashEntry trashed(Action action) {

        for (TrashEntry entry : server.trash()) {
            if (entry.storedAs().equals(action.storedAs())) {
                return entry;
            }
        }

        throw new InstallException("That removal is not in the trash any more.");
    }

}
