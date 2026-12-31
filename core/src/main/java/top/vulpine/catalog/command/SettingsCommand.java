package top.vulpine.catalog.command;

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
import top.vulpine.catalog.command.service.Scopes;
import top.vulpine.catalog.modrinth.model.ReleaseChannel;
import top.vulpine.catalog.platform.Viewer;
import top.vulpine.catalog.tracking.model.TrackedPlugin;

import java.util.Locale;

import static top.vulpine.catalog.command.service.Chat.send;

/**
 * {@code /catalog settings} and the setting subcommands.
 */
public final class SettingsCommand implements OrphanCommand {

    private final ClickContext context;

    private final Scopes scopes;

    public SettingsCommand(ClickContext context, Scopes scopes) {
        this.context = context;
        this.scopes = scopes;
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

    @Subcommand({"auto", "on <server> auto"})
    @Description("Whether a plugin updates itself automatically")
    @RequiresPermission(value = "command.settings", acts = true)
    public void auto(Caller caller,
                     @Named("plugin") @Single @SuggestWith(Suggestions.Tracked.class) String query,
                     @Named("state") Toggle state) {

        Viewer viewer = caller.viewer();
        String data = context.take(viewer);

        scopes.act(caller, query, (scope, tracked) -> {
            scope.server().setAutoUpdate(tracked, state.on(), viewer.name());
            scope.redraw().then(viewer, data, Outcomes.autoSet(tracked.displayName(), state.on()));
        });
    }

    @Subcommand({"soak", "on <server> soak"})
    @Description("How long a build must be public before this plugin automatically installs it")
    @RequiresPermission(value = "command.settings", acts = true)
    public void soak(Caller caller,
                     @Named("plugin") @Single @SuggestWith(Suggestions.Tracked.class) String query,
                     @Named("window") String window) {

        Viewer viewer = caller.viewer();
        String data = context.take(viewer);
        Integer minutes = parseSoak(window);

        scopes.act(caller, query, (scope, tracked) -> {

            if (minutes == null) {
                send(viewer, Outcomes.badSoak());
                return;
            }

            scope.server().setSoak(tracked, minutes, viewer.name());
            scope.redraw().then(viewer, data, Outcomes.soakSet(tracked.displayName(), minutes,
                    scope.server().defaultSoakMinutes()));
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

    @Subcommand({"channel", "on <server> channel"})
    @Description("Which builds a plugin should follow")
    @RequiresPermission(value = "command.channel", acts = true)
    public void channel(Caller caller,
                        @Named("plugin") @Single @SuggestWith(Suggestions.Tracked.class) String query,
                        @Named("channel") ReleaseChannel channel) {

        Viewer viewer = caller.viewer();
        String data = context.take(viewer);

        scopes.act(caller, query, (scope, tracked) -> {
            scope.server().setChannel(tracked, channel, viewer.name());
            scope.redraw().then(viewer, data, Outcomes.channelSet(tracked.displayName(), channel));
        });
    }

    @Subcommand({"hold", "on <server> hold"})
    @Description("Freeze a plugin at its installed version")
    @RequiresPermission(value = "command.hold", acts = true)
    public void hold(Caller caller,
                     @Named("plugin") @SuggestWith(Suggestions.Holdable.class) String query) {
        setHeld(caller, query, true);
    }

    @Subcommand({"unhold", "on <server> unhold"})
    @Description("Let a plugin be updated again")
    @RequiresPermission(value = "command.hold", acts = true)
    public void unhold(Caller caller,
                       @Named("plugin") @SuggestWith(Suggestions.Held.class) String query) {
        setHeld(caller, query, false);
    }

    private void setHeld(Caller caller, String query, boolean held) {

        Viewer viewer = caller.viewer();
        String data = context.take(viewer);

        scopes.act(caller, query, (scope, tracked) -> {
            scope.server().setHeld(tracked, held, viewer.name());
            scope.redraw().then(viewer, data, Outcomes.held(tracked.displayName(), held));
        });
    }

}
