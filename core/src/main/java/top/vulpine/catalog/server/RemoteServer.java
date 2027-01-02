package top.vulpine.catalog.server;

import com.google.gson.JsonElement;
import lombok.experimental.Delegate;
import top.vulpine.catalog.history.Event;
import top.vulpine.catalog.install.Installer;
import top.vulpine.catalog.jar.model.InstalledJar;
import top.vulpine.catalog.json.Json;
import top.vulpine.catalog.modrinth.model.ModrinthVersion;
import top.vulpine.catalog.modrinth.model.ReleaseChannel;
import top.vulpine.catalog.tracking.model.TrackedPlugin;
import top.vulpine.catalog.trash.model.TrashEntry;

import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Another server on the network.
 *
 * <p>Its state is what it last published. Actions are sent to it and block until it answers.</p>
 */
public final class RemoteServer implements Server {

    private final Supplier<ServerState> published;

    private final Function<Action, JsonElement> ask;

    /** Null after an action. It is then read again. */
    private volatile ServerState state;

    /**
     * @param state     what it last published
     * @param published reads what it last published again
     * @param ask       sends it an action and waits for the result
     */
    public RemoteServer(ServerState state, Supplier<ServerState> published, Function<Action, JsonElement> ask) {
        this.state = state;
        this.published = published;
        this.ask = ask;
    }

    @Delegate(types = ServerState.class)
    private ServerState state() {

        ServerState current = state;

        if (current == null) {
            current = published.get();
            state = current;
        }

        return current;
    }

    @Override
    public void refreshUpdates() {
        ask(action(Action.Kind.REFRESH_UPDATES, null), Void.class);
    }

    @Override
    public void stage(TrackedPlugin plugin, ModrinthVersion version, Event as, String by) {
        ask(action(Action.Kind.STAGE, by).versionId(version.id()).as(as), Void.class);
    }

    @Override
    public boolean cancelUpdate(TrackedPlugin plugin, String by) {
        return ask(about(Action.Kind.CANCEL_UPDATE, plugin, by), boolean.class);
    }

    @Override
    public void install(List<Installer.Pending> pending, String by) {

        List<Action.Build> builds = pending.stream()
                .map(one -> new Action.Build(one.version().id(), one.channel(), one.explicit(), one.requiredBy()))
                .toList();

        ask(action(Action.Kind.INSTALL, by).builds(builds), Void.class);
    }

    @Override
    public TrashEntry uninstall(TrackedPlugin plugin, String by) {
        return ask(about(Action.Kind.UNINSTALL, plugin, by), TrashEntry.class);
    }

    @Override
    public boolean restore(TrashEntry entry, String by) {
        return ask(action(Action.Kind.RESTORE, by).storedAs(entry.storedAs()), boolean.class);
    }

    @Override
    public void discardTrashed(TrashEntry entry, String by) {
        ask(action(Action.Kind.DISCARD_TRASHED, by).storedAs(entry.storedAs()), Void.class);
    }

    @Override
    public int emptyTrash(String by) {
        return ask(action(Action.Kind.EMPTY_TRASH, by), int.class);
    }

    @Override
    public void setChannel(TrackedPlugin plugin, ReleaseChannel channel, String by) {
        ask(about(Action.Kind.SET_CHANNEL, plugin, by).channel(channel), Void.class);
    }

    @Override
    public void setAutoUpdate(TrackedPlugin plugin, boolean on, String by) {
        ask(about(Action.Kind.SET_AUTO_UPDATE, plugin, by).on(on), Void.class);
    }

    @Override
    public void setSoak(TrackedPlugin plugin, int minutes, String by) {
        ask(about(Action.Kind.SET_SOAK, plugin, by).minutes(minutes), Void.class);
    }

    @Override
    public void setHeld(TrackedPlugin plugin, boolean held, String by) {
        ask(about(Action.Kind.SET_HELD, plugin, by).on(held), Void.class);
    }

    @Override
    public void untrack(TrackedPlugin plugin, String by) {
        ask(about(Action.Kind.UNTRACK, plugin, by), Void.class);
    }

    @Override
    public boolean track(InstalledJar jar, String by) {
        return ask(action(Action.Kind.TRACK, by).fileName(jar.fileName()), boolean.class);
    }

    private static Action.ActionBuilder action(Action.Kind kind, String by) {
        return Action.builder().kind(kind).by(by);
    }

    private static Action.ActionBuilder about(Action.Kind kind, TrackedPlugin plugin, String by) {
        return action(kind, by).projectId(plugin.projectId());
    }

    private <T> T ask(Action.ActionBuilder action, Class<T> result) {

        try {
            return Json.compact().fromJson(ask.apply(action.build()), result);
        } finally {
            state = null;
        }
    }

}
