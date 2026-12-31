package top.vulpine.catalog.command.screen;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.TextColor;
import top.vulpine.catalog.Catalog;
import top.vulpine.catalog.command.permission.Permitted;
import top.vulpine.catalog.tracking.model.TrackedPlugin;

import java.util.ArrayList;
import java.util.List;

import static top.vulpine.catalog.command.screen.widget.Format.*;
import static top.vulpine.catalog.command.screen.widget.Palette.*;
import static top.vulpine.catalog.command.screen.widget.Widgets.*;

/**
 * The join notice.
 */
public final class JoinNotice {

    /** How many names a row shows before the rest is counted. */
    private static final int NOTICE_NAMES = 3;

    /** How many servers are named after a plugin before the rest is counted. */
    private static final int NOTICE_SERVERS = 3;

    /** How many plugins a row's hover lists before the rest is counted. */
    private static final int NOTICE_PLUGINS = 10;

    private JoinNotice() {
    }

    /**
     * One row per fact in order of urgency. The buttons come last.
     *
     * @param updatable whether there is anything Update all would download
     * @param network   whether the notice is about several servers
     * @param proxy     whether the notice is about the proxy alone
     */
    public static List<Component> notice(List<Notice> notices, boolean updatable, boolean network,
                                         boolean proxy) {

        String about = network ? Catalog.EVERY_SERVER : null;
        String where = network ? "network" : proxy ? "proxy" : null;

        List<Component> out = new ArrayList<>();

        out.add(line()
                .append(title("Catalog", BRAND))
                .append(where(where))
                .append(Component.text("  updates", MUTED))
                .build());

        for (Notice notice : notices) {
            out.add(fact(notice, about));
        }

        List<Component> row = new ArrayList<>();

        if (updatable) {
            row.add(button("Update all", on("/catalog update all", about), BRAND, "Update all plugins"));
        }

        row.add(button("List", on("/catalog list", about), MUTED, "Open the plugin list"));
        row.add(button("History", on("/catalog history", about), MUTED, "What Catalog has done"));

        out.add(buttons(row));

        return out;
    }

    /**
     * @param about what its commands name after {@code on}, or null for this server
     */
    private static Component fact(Notice notice, String about) {

        List<Notice.Plugin> plugins = notice.plugins();
        int count = plugins.size();

        String words = switch (notice.kind()) {
            case DID_NOT_ENABLE -> "did not enable";
            case DID_NOT_APPLY -> "did not apply";
            case AUTO_UPDATE_FAILED -> count == 1 ? "auto-update failed" : "auto-updates failed";
            case APPLIED -> "applied";
            case WAITING -> "waiting for a restart";
            case AVAILABLE -> "available";
        };

        TextColor colour = switch (notice.kind()) {
            case DID_NOT_ENABLE, DID_NOT_APPLY, AUTO_UPDATE_FAILED -> PENDING;
            case APPLIED -> DONE;
            case WAITING, AVAILABLE -> BRAND;
        };

        String meaning = switch (notice.kind()) {
            case DID_NOT_ENABLE -> "Not enabled by the server after the last restart";
            case DID_NOT_APPLY -> "Downloaded, not installed by the last restart";
            case AUTO_UPDATE_FAILED -> "Not updated automatically";
            case APPLIED -> "Installed by the last restart";
            case WAITING -> "Downloaded, installs on the next restart";
            case AVAILABLE -> "A newer build is on Modrinth";
        };

        String opened = switch (notice.kind()) {
            case APPLIED -> "/catalog history --event update";
            case DID_NOT_ENABLE, DID_NOT_APPLY -> "/catalog history --event failed";
            case AUTO_UPDATE_FAILED, AVAILABLE -> "/catalog list --updates";
            case WAITING -> "/catalog list --restart";
        };

        String command = on(opened, about);

        TextComponent.Builder info = Component.text()
                .append(Component.text(meaning, MUTED))
                .append(Component.newline());

        for (Notice.Plugin plugin : plugins.subList(0, Math.min(count, NOTICE_PLUGINS))) {
            info.append(Component.newline()).append(Component.text(plugin.name(), TEXT))
                    .append(details(plugin.places(), about != null));
        }

        if (count > NOTICE_PLUGINS) {
            info.append(more("", count - NOTICE_PLUGINS));
        }

        Component denied = info.build();
        Component hover = denied.append(Component.newline()).append(Component.newline())
                .append(explain(opened.startsWith("/catalog history")
                        ? "Open the history" : "Open the plugin list", command));

        TextComponent.Builder row = line()
                .append(Component.text(INDENT))
                .append(Permitted.link(Component.text(count, colour), command, hover, denied))
                .append(Permitted.link(Component.text(" " + words + "  ", MUTED), command, hover, denied));

        List<Notice.Plugin> named = plugins.subList(0, Math.min(count, NOTICE_NAMES));

        for (int i = 0; i < named.size(); i++) {

            Notice.Plugin plugin = named.get(i);
            List<Notice.Place> places = plugin.places();

            if (i > 0) {
                row.append(Permitted.link(Component.text(", ", TEXT), command, hover, denied));
            }

            row.append(Permitted.link(Component.text(plugin.name(), TEXT), command, hover, denied));

            if (about != null) {
                String servers = names(places.stream().map(Notice.Place::server).toList(), NOTICE_SERVERS);
                row.append(Permitted.link(Component.text(" (" + servers + ")", MUTED), command, hover, denied));
            }

            Notice.Rollback rollback = places.size() == 1 ? places.get(0).rollback() : null;

            if (rollback != null) {
                row.append(Component.space())
                        .append(rollbackIcon(rollback.command(), rollback.to(), rollback.gone()));
            }
        }

        if (count > NOTICE_NAMES) {
            String more = on("/catalog list", about);
            row.append(Permitted.link(Component.text(" and " + (count - NOTICE_NAMES) + " more", MUTED), more,
                    explain("Open the plugin list", more), null));
        }

        return row.build();
    }

    /**
     * What goes under a plugin's name in a hover.
     *
     * @param network whether each server gets its own line
     */
    private static Component details(List<Notice.Place> places, boolean network) {

        TextComponent.Builder out = Component.text();
        String indent = network ? INDENT + INDENT : INDENT;

        for (Notice.Place place : places.subList(0, Math.min(places.size(), NOTICE_SERVERS))) {

            if (network) {
                out.append(Component.newline()).append(Component.text(INDENT + place.server(), TEXT));
            }

            if (place.detail() != null) {
                out.append(Component.text("  " + place.detail(), MUTED));
            }

            if (place.reason() != null) {
                out.append(Component.newline())
                        .append(Component.text(indent + "Reason: " + place.reason(), MUTED));
            }
        }

        if (places.size() > NOTICE_SERVERS) {
            out.append(more(INDENT, places.size() - NOTICE_SERVERS));
        }

        return out.build();
    }

    private static Component more(String indent, int count) {
        return Component.newline().append(Component.text(indent + "and " + count + " more", MUTED));
    }

    /**
     * @return the switch back to the build the last update replaced
     */
    public static String rollbackCommand(TrackedPlugin plugin) {
        return "/catalog install " + key(plugin) + " " + plugin.previousVersionId();
    }

    /**
     * The button that switches a plugin back to the build its last update replaced. It is grey and
     * does nothing when that build is gone from Modrinth.
     */
    public static Component rollbackIcon(String command, String to, boolean gone) {

        if (gone) {
            return Component.text("[", MUTED)
                    .append(Component.text("«", MUTED))
                    .append(Component.text("]", MUTED))
                    .hoverEvent(HoverEvent.showText(
                            Component.text("The previous build was removed from Modrinth", MUTED)));
        }

        return icon("«", BRAND, command, "Roll back to " + to);
    }

}
