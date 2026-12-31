package top.vulpine.catalog.command.screen;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.HoverEvent;
import top.vulpine.catalog.command.argument.ChosenServers;
import top.vulpine.catalog.command.argument.ListFilter;
import top.vulpine.catalog.command.navigation.Screen;
import top.vulpine.catalog.command.permission.Permitted;
import top.vulpine.catalog.network.model.Peer;
import top.vulpine.catalog.tracking.model.TrackedPlugin;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import static top.vulpine.catalog.command.screen.widget.Format.*;
import static top.vulpine.catalog.command.screen.widget.Palette.*;
import static top.vulpine.catalog.command.screen.widget.Widgets.*;

/**
 * The plugins on several servers as one list.
 */
public final class AllPluginsPage {

    /** How many servers a row names before the rest are counted. */
    private static final int NAMED = 4;

    private AllPluginsPage() {
    }

    /**
     * A plugin and the servers it is on.
     *
     * @param plugin   the plugin as the first server has it
     * @param outdated the servers with an update for it
     */
    private record Row(TrackedPlugin plugin, List<Peer> servers, List<Peer> outdated) {
    }

    /**
     * @param peers     the servers in the order their names are shown
     * @param about     what the list names after {@code on}
     * @param self      the name of this server
     * @param updatable whether the viewer can update a server's plugins now
     */
    public static List<Component> list(List<Peer> peers, String about, String self,
                                       Set<ListFilter> filters, Predicate<Peer> updatable) {

        String screen = new Screen.ListScreen(filters, about).token();
        List<Row> every = rows(peers, Set.of());
        List<Row> shown = filters.isEmpty() ? every : rows(peers, filters);

        List<Component> out = new ArrayList<>();

        out.add(ListPage.header(about, every.size(),
                every.stream().filter(row -> !row.outdated().isEmpty()).count()));

        if (!filters.isEmpty()) {
            out.add(ListPage.filtersLine(filters, about, screen));
        }

        List<Peer> unreached = peers.stream()
                .filter(peer -> peer.state() != null && peer.state().unreachable() != null).toList();

        if (!unreached.isEmpty()) {
            out.add(Component.empty());
            unreached.forEach(peer -> out.add(ListPage.unreachable(peer.state(), peer.name() + " ")));
        }

        out.add(Component.empty());

        for (Row row : shown) {
            out.add(rowOf(row, about, self, updatable, screen));
        }

        if (shown.isEmpty()) {
            out.add(Component.text(INDENT + "No plugins match", MUTED));
        }

        out.add(Component.empty());

        List<Component> footer = new ArrayList<>();

        if (every.stream().flatMap(row -> row.outdated().stream()).anyMatch(updatable)) {
            footer.add(button("Update all", from(on("/catalog update all", about), screen), BRAND,
                    "Update all plugins on " + ChosenServers.shown(about)));
        }

        footer.add(button("History", on("/catalog history", about), MUTED, "What Catalog has done"));
        footer.add(networkButton());
        out.add(buttons(footer));

        return out;
    }

    /**
     * The plugins the filters keep. The ones with an update come first.
     */
    private static List<Row> rows(List<Peer> peers, Set<ListFilter> filters) {

        Map<String, Row> rows = new LinkedHashMap<>();

        for (Peer peer : peers) {

            if (peer.state() == null) {
                continue;
            }

            for (TrackedPlugin plugin : peer.state().plugins()) {

                if (!ListFilter.keeps(filters, plugin, peer.state().updates())) {
                    continue;
                }

                Row row = rows.computeIfAbsent(plugin.projectId(),
                        id -> new Row(plugin, new ArrayList<>(), new ArrayList<>()));
                row.servers().add(peer);

                if (ListFilter.UPDATES.keeps(plugin, peer.state().updates())) {
                    row.outdated().add(peer);
                }
            }
        }

        return rows.values().stream()
                .sorted(Comparator.comparing((Row row) -> row.outdated().isEmpty())
                        .thenComparing(row -> row.plugin().displayName().toLowerCase(Locale.ROOT)))
                .toList();
    }

    private static Component rowOf(Row row, String about, String self, Predicate<Peer> updatable, String screen) {

        TextComponent.Builder line = line()
                .append(Component.text(INDENT))
                .append(name(row, self, screen));

        if (!row.outdated().isEmpty()) {
            line.append(Component.space()).append(update(row, about, updatable, screen));
        }

        return line.append(Component.text("  ")).append(servers(row, screen)).build();
    }

    /**
     * The plugin's name. A click opens its page on the first server that has it.
     */
    private static Component name(Row row, String self, String screen) {

        String first = row.servers().get(0).name();
        String command = on("/catalog info " + key(row.plugin()), first.equals(self) ? null : first);
        Component name = Component.text(row.plugin().displayName(), TEXT);

        return Permitted.link(name, from(command, screen), explain("Open the plugin page", command), null);
    }

    private static Component update(Row row, String about, Predicate<Peer> updatable, String screen) {

        List<Peer> updated = row.outdated().stream().filter(updatable).toList();

        if (updated.isEmpty()) {
            return Component.text("↑", BRAND).hoverEvent(HoverEvent.showText(
                    Component.text("Update available on " + named(row.outdated()), TEXT)));
        }

        return icon("↑", BRAND, from(on("/catalog update " + key(row.plugin()), about), screen),
                "Download the update on " + named(updated));
    }

    /**
     * The servers that have the plugin. The hover holds the version on each.
     */
    private static Component servers(Row row, String screen) {

        TextComponent.Builder versions = Component.text()
                .append(Component.text(row.plugin().displayName(), TEXT));

        for (Peer peer : row.servers()) {
            versions.append(Component.newline())
                    .append(ServersPage.hoverRow(peer, row.plugin().projectId()));
        }

        Component hover = versions.build();
        String command = "/catalog servers " + key(row.plugin());

        return Permitted.link(Component.text(named(row.servers()), MUTED), from(command, screen),
                hover.append(Component.newline()).append(Component.newline())
                        .append(explain("Manage it on each server", command)), hover);
    }

    private static String named(List<Peer> peers) {
        return names(peers.stream().map(Peer::name).toList(), NAMED);
    }

}
