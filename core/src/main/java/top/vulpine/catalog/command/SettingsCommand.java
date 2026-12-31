package top.vulpine.catalog.command;

import net.kyori.adventure.text.Component;
import revxrsal.commands.annotation.Description;
import revxrsal.commands.annotation.Named;
import revxrsal.commands.annotation.Single;
import revxrsal.commands.annotation.Subcommand;
import revxrsal.commands.annotation.SuggestWith;
import revxrsal.commands.orphan.OrphanCommand;
import top.vulpine.catalog.command.argument.Caller;
import top.vulpine.catalog.command.argument.Suggestions;
import top.vulpine.catalog.command.argument.Toggle;
import top.vulpine.catalog.command.navigation.ClickContext;
import top.vulpine.catalog.command.navigation.Press;
import top.vulpine.catalog.command.permission.RequiresPermission;
import top.vulpine.catalog.command.screen.Outcomes;
import top.vulpine.catalog.command.service.Everywhere;
import top.vulpine.catalog.command.service.Scope;
import top.vulpine.catalog.command.service.Scopes;
import top.vulpine.catalog.modrinth.model.ReleaseChannel;
import top.vulpine.catalog.platform.Viewer;
import top.vulpine.catalog.tracking.model.TrackedPlugin;

import java.util.Locale;
import java.util.function.BiFunction;

import static top.vulpine.catalog.command.service.Chat.send;

/**
 * {@code /catalog settings} and the setting subcommands.
 */
public final class SettingsCommand implements OrphanCommand {

    private final ClickContext context;

    private final Scopes scopes;

    private final Everywhere everywhere;

    public SettingsCommand(ClickContext context, Scopes scopes, Everywhere everywhere) {
        this.context = context;
        this.scopes = scopes;
        this.everywhere = everywhere;
    }

    @Subcommand({"settings", "on <server> settings"})
    @Description("View the settings menu for a plugin")
    @RequiresPermission("command.settings")
    public void settings(Caller caller,
                         @Named("plugin") @SuggestWith(Suggestions.Tracked.class) String query) {

        Viewer viewer = caller.viewer();
        String from = Press.screenOf(context.take(viewer));

        scopes.run(caller, scope -> {

            TrackedPlugin tracked = scope.lookup().resolve(query);

            if (tracked == null) {
                send(viewer, Outcomes.unknownPlugin(query));
                return;
            }

            scope.screens().showSettings(viewer, tracked, from);
        });
    }

    @Subcommand({"auto", "on <server> auto", "on all auto"})
    @Description("Whether a plugin updates itself automatically")
    @RequiresPermission(value = "command.settings", acts = true)
    public void auto(Caller caller,
                     @Named("plugin") @Single @SuggestWith(Suggestions.Tracked.class) String query,
                     @Named("state") Toggle state) {

        set(caller, query, (scope, tracked) -> {
            scope.server().setAutoUpdate(tracked, state.on(), caller.viewer().name());
            return Outcomes.autoSet(tracked.displayName(), state.on());
        });
    }

    @Subcommand({"soak", "on <server> soak", "on all soak"})
    @Description("How long a build must be public before this plugin automatically installs it")
    @RequiresPermission(value = "command.settings", acts = true)
    public void soak(Caller caller,
                     @Named("plugin") @Single @SuggestWith(Suggestions.Tracked.class) String query,
                     @Named("window") String window) {

        Integer minutes = parseSoak(window);

        if (minutes == null) {
            send(caller.viewer(), Outcomes.badSoak());
            return;
        }

        set(caller, query, (scope, tracked) -> {
            scope.server().setSoak(tracked, minutes, caller.viewer().name());
            return Outcomes.soakSet(tracked.displayName(), minutes, scope.server().defaultSoakMinutes());
        });
    }

    /**
     * Reads a soak window.
     *
     * @param window minutes, or a value suffixed with m or h, or "default" to follow the config
     * @return the window in minutes, {@link TrackedPlugin#INHERIT_SOAK} for the default, or null if
     *         it could not be read
     */
    private static Integer parseSoak(String window) {

        String value = ClickContext.strip(window).trim().toLowerCase(Locale.ROOT);

        if (value.equals("default") || value.equals("inherit")) {
            return TrackedPlugin.INHERIT_SOAK;
        }

        int scale = value.endsWith("h") ? 60 : 1;

        if (value.endsWith("h") || value.endsWith("m")) {
            value = value.substring(0, value.length() - 1);
        }

        try {
            return Math.max(Integer.parseInt(value.trim()), 0) * scale;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Subcommand({"channel", "on <server> channel", "on all channel"})
    @Description("Which builds a plugin should follow")
    @RequiresPermission(value = "command.channel", acts = true)
    public void channel(Caller caller,
                        @Named("plugin") @Single @SuggestWith(Suggestions.Tracked.class) String query,
                        @Named("channel") ReleaseChannel channel) {

        set(caller, query, (scope, tracked) -> {
            scope.server().setChannel(tracked, channel, caller.viewer().name());
            return Outcomes.channelSet(tracked.displayName(), channel);
        });
    }

    @Subcommand({"hold", "on <server> hold", "on all hold"})
    @Description("Freeze a plugin at its installed version")
    @RequiresPermission(value = "command.hold", acts = true)
    public void hold(Caller caller,
                     @Named("plugin") @SuggestWith(Suggestions.Holdable.class) String query) {
        setHeld(caller, query, true);
    }

    @Subcommand({"unhold", "on <server> unhold", "on all unhold"})
    @Description("Let a plugin be updated again")
    @RequiresPermission(value = "command.hold", acts = true)
    public void unhold(Caller caller,
                       @Named("plugin") @SuggestWith(Suggestions.Held.class) String query) {
        setHeld(caller, query, false);
    }

    private void setHeld(Caller caller, String query, boolean held) {
        set(caller, query, (scope, tracked) -> {
            scope.server().setHeld(tracked, held, caller.viewer().name());
            return Outcomes.held(tracked.displayName(), held);
        });
    }

    /**
     * Changes a plugin's setting on the servers the command is about.
     *
     * @param change changes it on one server and says what happened
     */
    private void set(Caller caller, String query, BiFunction<Scope, TrackedPlugin, Component> change) {

        Viewer viewer = caller.viewer();
        String data = context.take(viewer);

        if (caller.several()) {
            everywhere.change(caller, query, data, change);
            return;
        }

        scopes.act(caller, query, (scope, tracked) ->
                scope.redraw().then(viewer, data, change.apply(scope, tracked)));
    }

}
