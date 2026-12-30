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
import top.vulpine.catalog.command.service.Lookup;
import top.vulpine.catalog.command.service.Redraw;
import top.vulpine.catalog.command.service.Scopes;
import top.vulpine.catalog.modrinth.model.ReleaseChannel;
import top.vulpine.catalog.platform.Viewer;
import top.vulpine.catalog.server.Server;
import top.vulpine.catalog.tracking.model.TrackedPlugin;

import java.util.Locale;

import static top.vulpine.catalog.command.service.Chat.send;

/**
 * {@code /catalog settings} and the setting subcommands.
 */
public final class SettingsCommand implements OrphanCommand {

    private final Server server;

    private final ClickContext context;

    private final Lookup lookup;

    private final Scopes scopes;

    private final Redraw redraw;

    public SettingsCommand(Server server, ClickContext context, Lookup lookup, Scopes scopes, Redraw redraw) {
        this.server = server;
        this.context = context;
        this.lookup = lookup;
        this.scopes = scopes;
        this.redraw = redraw;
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

    @Subcommand("auto")
    @Description("Whether a plugin updates itself automatically")
    @RequiresPermission("command.settings")
    public void auto(Viewer viewer,
                     @Named("plugin") @Single @SuggestWith(Suggestions.Tracked.class) String query,
                     @Named("state") Toggle state) {

        TrackedPlugin tracked = lookup.resolve(query);

        if (tracked == null) {
            send(viewer, Outcomes.unknownPlugin(query));
            return;
        }

        server.setAutoUpdate(tracked, state.on(), viewer.name());
        redraw.then(viewer, context.take(viewer), Outcomes.autoSet(tracked.displayName(), state.on()));
    }

    @Subcommand("soak")
    @Description("How long a build must be public before this plugin automatically installs it")
    @RequiresPermission("command.settings")
    public void soak(Viewer viewer,
                     @Named("plugin") @Single @SuggestWith(Suggestions.Tracked.class) String query,
                     @Named("window") String window) {

        TrackedPlugin tracked = lookup.resolve(query);

        if (tracked == null) {
            send(viewer, Outcomes.unknownPlugin(query));
            return;
        }

        Integer minutes = parseSoak(window);

        if (minutes == null) {
            send(viewer, Outcomes.badSoak());
            return;
        }

        server.setSoak(tracked, minutes, viewer.name());
        redraw.then(viewer, context.take(viewer), Outcomes.soakSet(tracked.displayName(), minutes,
                server.defaultSoakMinutes()));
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

    @Subcommand("channel")
    @Description("Which builds a plugin should follow")
    @RequiresPermission("command.channel")
    public void channel(Viewer viewer,
                        @Named("plugin") @Single @SuggestWith(Suggestions.Tracked.class) String query,
                        @Named("channel") ReleaseChannel channel) {

        TrackedPlugin tracked = lookup.resolve(query);

        if (tracked == null) {
            send(viewer, Outcomes.unknownPlugin(query));
            return;
        }

        server.setChannel(tracked, channel, viewer.name());
        redraw.then(viewer, context.take(viewer), Outcomes.channelSet(tracked.displayName(), channel));
    }

    @Subcommand("hold")
    @Description("Freeze a plugin at its installed version")
    @RequiresPermission("command.hold")
    public void hold(Viewer viewer,
                     @Named("plugin") @SuggestWith(Suggestions.Holdable.class) String query) {
        setHeld(viewer, query, true);
    }

    @Subcommand("unhold")
    @Description("Let a plugin be updated again")
    @RequiresPermission("command.hold")
    public void unhold(Viewer viewer,
                       @Named("plugin") @SuggestWith(Suggestions.Held.class) String query) {
        setHeld(viewer, query, false);
    }

    private void setHeld(Viewer viewer, String query, boolean held) {

        TrackedPlugin tracked = lookup.resolve(query);

        if (tracked == null) {
            send(viewer, Outcomes.unknownPlugin(query));
            return;
        }

        server.setHeld(tracked, held, viewer.name());
        redraw.then(viewer, context.take(viewer), Outcomes.held(tracked.displayName(), held));
    }

}
