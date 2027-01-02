package top.vulpine.catalog.server;

import com.google.gson.JsonElement;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import top.vulpine.catalog.history.Event;
import top.vulpine.catalog.install.InstallException;
import top.vulpine.catalog.install.Installer;
import top.vulpine.catalog.jar.model.InstalledJar;
import top.vulpine.catalog.json.Json;
import top.vulpine.catalog.modrinth.model.ModrinthProject;
import top.vulpine.catalog.modrinth.model.ModrinthVersion;
import top.vulpine.catalog.modrinth.model.ReleaseChannel;
import top.vulpine.catalog.tracking.model.TrackedPlugin;
import top.vulpine.catalog.trash.model.TrashEntry;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every action of a {@link RemoteServer} through JSON to {@link Actions}.
 */
@DisplayName("Actions")
class ActionsTest {

    private static final String BY = "Vulpine";

    /** What the server holds. */
    private final TrackedPlugin plugin = plugin("p1");

    private final TrashEntry removal = Json.gson().fromJson("{\"stored_as\": \"1-Vault.jar\"}", TrashEntry.class);

    private final InstalledJar jar = Json.gson().fromJson("{\"file_name\": \"WorldEdit.jar\"}", InstalledJar.class);

    /** The last action that reached the server and its arguments. */
    private String called;

    private List<Object> arguments;

    /** What the server returns next. */
    private Object result;

    private final Set<Action.Kind> sent = EnumSet.noneOf(Action.Kind.class);

    private RemoteServer remote;

    @BeforeEach
    void setUp() {

        ServerState held = (ServerState) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{Server.class}, this::answer);

        Actions actions = new Actions((Server) held, id -> version(id, id.equals("v1") ? "p1" : "p2"),
                ActionsTest::project);

        // The sender holds copies. The server has to find its own.
        ServerState published = Snapshot.builder().plugins(List.of(plugin("p1"))).build();

        remote = new RemoteServer(published, () -> published, action -> {
            sent.add(action.kind());
            JsonElement answer = actions.run(Json.gson().fromJson(Json.gson().toJson(action), Action.class));
            return Json.gson().fromJson(Json.gson().toJson(answer), JsonElement.class);
        });
    }

    private Object answer(Object proxy, Method method, Object[] given) throws InvocationTargetException {

        return switch (method.getName()) {
            case "plugin" -> given[0].equals("p1") ? plugin : null;
            case "plugins" -> List.of(plugin);
            case "trash" -> List.of(removal);
            case "untracked" -> List.of(jar);
            case "isSelf" -> given[0] == plugin && "Catalog".equals(plugin.name());
            default -> {
                called = method.getName();
                arguments = given == null ? List.of() : Arrays.asList(given);
                yield result;
            }
        };
    }

    private static TrackedPlugin plugin(String id) {
        TrackedPlugin plugin = new TrackedPlugin();
        plugin.projectId(id);
        plugin.name("LuckPerms");
        return plugin;
    }

    private static ModrinthVersion version(String id, String project) {
        return Json.gson().fromJson("{\"id\": \"" + id + "\", \"project_id\": \"" + project + "\"}",
                ModrinthVersion.class);
    }

    private static ModrinthProject project(String id) {
        return Json.gson().fromJson("{\"id\": \"" + id + "\", \"title\": \"Project " + id + "\"}",
                ModrinthProject.class);
    }

    private void reached(String method, Object... given) {
        assertEquals(method, called);
        assertEquals(Arrays.asList(given), arguments);
    }

    @Test
    @DisplayName("every action reaches the server with what it holds itself")
    void everyAction() {

        TrackedPlugin copy = plugin("p1");

        remote.stage(copy, version("v1", "p1"), Event.ROLLED_BACK, BY);
        assertEquals("stage", called);
        assertSame(plugin, arguments.get(0));
        assertEquals("v1", ((ModrinthVersion) arguments.get(1)).id());
        assertEquals(List.of(Event.ROLLED_BACK, BY), arguments.subList(2, 4));

        remote.install(List.of(new Installer.Pending(project("p2"), version("v2", "p2"), ReleaseChannel.BETA,
                false, "LuckPerms")), BY);
        Installer.Pending pending = (Installer.Pending) ((List<?>) arguments.get(0)).get(0);
        assertEquals("install", called);
        assertEquals(List.of("p2", "v2", ReleaseChannel.BETA, false, "LuckPerms", BY),
                List.of(pending.project().id(), pending.version().id(), pending.channel(), pending.explicit(),
                        pending.requiredBy(), arguments.get(1)));

        result = false;
        assertFalse(remote.cancelUpdate(copy, BY));
        reached("cancelUpdate", plugin, BY);

        result = true;
        assertTrue(remote.restore(removal, BY));
        reached("restore", removal, BY);
        assertTrue(remote.track(jar, BY));
        reached("track", jar, BY);

        result = removal;
        assertEquals("1-Vault.jar", remote.uninstall(copy, BY).storedAs());
        reached("uninstall", plugin, BY);

        result = null;
        remote.refreshUpdates();
        reached("refreshUpdates");
        assertNull(remote.uninstall(copy, BY));
        remote.discardTrashed(removal, BY);
        reached("discardTrashed", removal, BY);
        remote.setChannel(copy, ReleaseChannel.ALPHA, BY);
        reached("setChannel", plugin, ReleaseChannel.ALPHA, BY);
        remote.setAutoUpdate(copy, true, BY);
        reached("setAutoUpdate", plugin, true, BY);
        remote.setSoak(copy, 45, BY);
        reached("setSoak", plugin, 45, BY);
        remote.setHeld(copy, true, BY);
        reached("setHeld", plugin, true, BY);
        remote.untrack(copy, BY);
        reached("untrack", plugin, BY);

        result = 4;
        assertEquals(4, remote.emptyTrash(BY));
        reached("emptyTrash", BY);

        assertEquals(EnumSet.allOf(Action.Kind.class), sent);
    }

    private String refused(Runnable action) {
        called = null;
        String reason = assertThrows(InstallException.class, action::run).getMessage();
        assertNull(called);
        return reason;
    }

    @Test
    @DisplayName("refuses what changed since the sender looked")
    void refused() {

        assertEquals("It is not installed any more.", refused(() -> remote.setHeld(plugin("p9"), true, BY)));
        assertEquals("That removal is not in the trash any more.", refused(() -> remote.restore(
                Json.gson().fromJson("{\"stored_as\": \"2-Vault.jar\"}", TrashEntry.class), BY)));
        assertEquals("Project p1 is already installed.", refused(() -> remote.install(List.of(
                new Installer.Pending(project("p1"), version("v1", "p1"), ReleaseChannel.RELEASE, true, null)), BY)));

        plugin.name("Catalog");
        assertEquals("Catalog cannot remove itself.", refused(() -> remote.uninstall(plugin("p1"), BY)));
    }

    @Test
    @DisplayName("refuses an action this Catalog does not know")
    void unknown() {

        Action newer = Json.gson().fromJson("{\"kind\": \"SOMETHING_NEW\", \"by\": \"Vulpine\"}", Action.class);

        assertThrows(InstallException.class, () -> new Actions(null, null, null).run(newer));
    }

    @Test
    @DisplayName("reads the state again after an action")
    void state() {

        ServerState before = Snapshot.builder().plugins(List.of(plugin)).build();
        ServerState after = Snapshot.builder().plugins(List.of()).build();
        RemoteServer server = new RemoteServer(before, () -> after, action -> null);

        assertEquals(1, server.plugins().size());
        server.untrack(plugin, BY);
        assertEquals(0, server.plugins().size());
    }

}
