package top.vulpine.catalog.command.screen;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import top.vulpine.catalog.command.navigation.Screen;
import top.vulpine.catalog.command.navigation.Trail;
import top.vulpine.catalog.command.permission.Permitted;
import top.vulpine.catalog.command.screen.widget.Widgets;
import top.vulpine.catalog.modrinth.model.ReleaseChannel;
import top.vulpine.catalog.tracking.model.TrackedPlugin;

import java.util.ArrayList;
import java.util.List;

import static top.vulpine.catalog.command.screen.widget.Format.*;
import static top.vulpine.catalog.command.screen.widget.Palette.*;
import static top.vulpine.catalog.command.screen.widget.Widgets.*;

/**
 * One plugin's settings.
 */
public final class SettingsPage {

    private static final int[] SOAK_PRESETS = {0, 30, 120, 360, 1440};

    private SettingsPage() {
    }

    /**
     * @param from   the trail the page was opened from, or null when the command was typed
     * @param server the server the plugin is on, or null for this one
     */
    public static List<Component> settings(TrackedPlugin plugin, int defaultSoak, String from, String server) {

        String key = key(plugin);
        String here = Trail.within(new Screen.SettingsScreen(key).token(), from);

        List<Component> out = new ArrayList<>();

        out.add(head(plugin.displayName(), server)
                .append(Component.text("  settings", MUTED))
                .build());

        out.add(line()
                .append(Component.text(INDENT + plugin.versionNumber(), MUTED))
                .append(Component.text(" · ", MUTED))
                .append(VersionsPage.channel(plugin.channel()))
                .build());

        out.add(Component.empty());

        out.add(field("Channel", channelChoices(plugin, key, here, server)));
        out.add(field("Auto-update", autoChoices(plugin, key, here, server)));

        // Soak only applies to automatic updates.
        if (plugin.autoUpdate()) {
            out.add(field("Soak", soakChoices(plugin, key, defaultSoak, here, server)));
        }

        out.add(field("Updates", holdChoices(plugin, key, here, server)));

        out.add(Component.empty());

        String untrack = on("/catalog untrack " + key, server);

        out.add(Permitted.unless(untrack, line()
                .append(Component.text(INDENT))
                .append(button("Untrack", from(untrack, here), DANGER,
                        "Stop tracking " + plugin.displayName()))
                .append(Component.text("  the jar is not removed", MUTED))
                .build(), Component.empty()));

        out.add(Component.empty());

        out.add(line()
                .append(Component.text(INDENT))
                .append(backOrInfo(from, key, server))
                .build());

        return out;
    }

    private static Component channelChoices(TrackedPlugin plugin, String key, String here, String server) {

        TextComponent.Builder out = Component.text();

        for (ReleaseChannel channel : ReleaseChannel.values()) {
            out.append(choice(channel.apiName(), "/catalog channel " + key + " " + channel.apiName(),
                    channel == plugin.channel(),
                    channel == ReleaseChannel.RELEASE
                            ? "Only offer stable builds"
                            : "Offer " + channel.apiName() + " builds, and anything more stable",
                    here, server));
        }

        return out.build();
    }

    private static Component autoChoices(TrackedPlugin plugin, String key, String here, String server) {

        return Component.text()
                .append(choice("on", "/catalog auto " + key + " on", plugin.autoUpdate(),
                        "Install updates automatically", here, server))
                .append(choice("off", "/catalog auto " + key + " off", !plugin.autoUpdate(),
                        "Only update manually", here, server))
                .build();
    }

    private static Component soakChoices(TrackedPlugin plugin, String key, int defaultSoak,
                                         String here, String server) {

        boolean inherits = plugin.soakMinutes() == TrackedPlugin.INHERIT_SOAK;

        TextComponent.Builder out = Component.text()
                .append(choice("default", "/catalog soak " + key + " default", inherits,
                        "Follow the config, currently " + soakLabel(defaultSoak), here, server));

        boolean custom = !inherits;

        for (int minutes : SOAK_PRESETS) {

            boolean selected = !inherits && plugin.soakMinutes() == minutes;
            custom &= !selected;

            out.append(choice(soakLabel(minutes), "/catalog soak " + key + " " + minutes, selected,
                    minutes == 0
                            ? "Install as soon as a build appears"
                            : "Wait " + soakLabel(minutes) + " after a build is published", here, server));
        }

        // A typed window that is not a preset is shown too.
        if (custom) {
            out.append(chosen(soakLabel(plugin.soakMinutes())));
        }

        return out.build();
    }

    private static Component holdChoices(TrackedPlugin plugin, String key, String here, String server) {

        return Component.text()
                .append(choice("offered", "/catalog unhold " + key, !plugin.isPinned(),
                        "Let this plugin be updated", here, server))
                .append(choice("held", "/catalog hold " + key, plugin.isPinned(),
                        "Freeze it at " + plugin.versionNumber() + " and stop offering updates", here, server))
                .build();
    }

    private static Component choice(String label, String command, boolean selected,
                                    String description, String here, String server) {
        return selected ? chosen(label)
                : Widgets.choice(label, from(on(command, server), here), description);
    }

}
