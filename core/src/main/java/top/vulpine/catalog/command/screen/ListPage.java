package top.vulpine.catalog.command.screen;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.HoverEvent;
import top.vulpine.catalog.command.argument.ListFilter;
import top.vulpine.catalog.command.navigation.Screen;
import top.vulpine.catalog.command.permission.Permitted;
import top.vulpine.catalog.jar.model.InstalledJar;
import top.vulpine.catalog.server.ServerState;
import top.vulpine.catalog.tracking.EnableCheck;
import top.vulpine.catalog.tracking.model.TrackedPlugin;
import top.vulpine.catalog.update.model.UpdateCandidate;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static top.vulpine.catalog.command.screen.widget.Format.*;
import static top.vulpine.catalog.command.screen.widget.Palette.*;
import static top.vulpine.catalog.command.screen.widget.Widgets.*;

/**
 * The plugin list.
 */
public final class ListPage {

    private ListPage() {
    }

    /**
     * @param server    the server's name, or null for this one
     * @param networked whether this server is on a network
     */
    public static List<Component> list(ServerState state, Set<ListFilter> filters, String server,
                                       boolean networked) {

        List<TrackedPlugin> plugins = state.plugins();
        Map<String, UpdateCandidate> updates = state.updates();
        Map<String, EnableCheck.Failure> notEnabled = new HashMap<>();

        for (EnableCheck.Failure failure : state.failures()) {
            notEnabled.put(failure.plugin().projectId(), failure);
        }

        String screen = new Screen.ListScreen(filters).token();
        List<TrackedPlugin> ordered = new ArrayList<>();

        for (TrackedPlugin plugin : plugins) {
            if (ListFilter.keeps(filters, plugin, updates)) {
                ordered.add(plugin);
            }
        }

        List<InstalledJar> jars = ListFilter.keepsUntracked(filters) ? state.untracked() : List.of();

        // Plugins waiting for a decision come first.
        ordered.sort(Comparator
                .comparing((TrackedPlugin plugin) -> !updates.containsKey(plugin.projectId()))
                .thenComparing(plugin -> plugin.displayName().toLowerCase(Locale.ROOT)));

        List<Component> out = new ArrayList<>();

        out.add(header(server, plugins.size(), updates.size()));

        if (!filters.isEmpty()) {
            out.add(filtersLine(filters, server, screen));
        }

        if (state.unreachable() != null) {
            out.add(Component.empty());
            out.add(unreachable(state, ""));
        }

        out.add(Component.empty());

        for (TrackedPlugin plugin : ordered) {
            out.add(row(plugin, updates.get(plugin.projectId()), notEnabled.get(plugin.projectId()),
                    state.isSelf(plugin), server, screen));
        }

        for (InstalledJar jar : jars) {
            out.add(untrackedRow(jar, server, screen));
        }

        if (ordered.isEmpty() && jars.isEmpty()) {
            out.add(Component.text(INDENT + "No plugins match", MUTED));
        }

        out.add(Component.empty());

        TextComponent.Builder footer = line().append(Component.text(INDENT));

        if (!updates.isEmpty()) {
            footer.append(button("Update all", from(on("/catalog update all", server), screen),
                    BRAND, "Update all plugins")).append(Component.space());
        }

        footer.append(button("Search", on("/catalog search ", server), MUTED, "Search Modrinth"))
                .append(Component.space())
                .append(button("Trash", on("/catalog trash", server), MUTED, "Show trashed plugins"))
                .append(Component.space())
                .append(button("History", on("/catalog history", server), MUTED, "What Catalog has done"));

        if (networked) {
            footer.append(Component.space()).append(networkButton());
        }

        out.add(footer.build());

        return out;
    }

    /**
     * @param server the server's name, or null for this one
     */
    static Component header(String server, int plugins, long updates) {

        TextComponent.Builder header = head("Catalog", server);

        header.append(Component.text("  " + plugins, TEXT))
                .append(Component.text(" plugins", MUTED));

        if (updates > 0) {
            header.append(Component.text(" · ", MUTED))
                    .append(Component.text(updates, BRAND))
                    .append(Component.text(" to update", MUTED));
        }

        return header.build();
    }

    /**
     * When Modrinth was last reached. The hover says why it was not since.
     *
     * @param prefix what goes before it in the brackets
     */
    static Component unreachable(ServerState state, String prefix) {
        return Component.text(INDENT + "(" + prefix + (state.checkedAt() == null ? "never checked"
                        : "last checked " + ago(state.checkedAt())) + ")", DANGER)
                .hoverEvent(HoverEvent.showText(Component.text(state.unreachable(), TEXT)));
    }

    /**
     * @param server the server the list is about, or null for this one
     */
    static Component filtersLine(Set<ListFilter> filters, String server, String screen) {
        return filtersLine(filters.stream().map(ListFilter::label).collect(Collectors.joining(", ")),
                from(on("/catalog list", server), screen));
    }

    public static Component filtersLine(String shown, String clear) {
        return line()
                .append(Component.text(INDENT + "Filters: ", MUTED))
                .append(Component.text(shown, TEXT))
                .append(Component.space())
                .append(button("Clear", clear, MUTED, "Remove the filters"))
                .build();
    }

    private static Component row(TrackedPlugin plugin, UpdateCandidate update,
                                 EnableCheck.Failure failure, boolean self, String server,
                                 String screen) {

        TextComponent.Builder row = line()
                .append(Component.text(INDENT))
                .append(name(plugin, server, screen));

        if (failure != null && failure.canRollBack()) {
            row.append(Component.space()).append(JoinNotice.rollbackIcon(
                    from(on(JoinNotice.rollbackCommand(plugin), server), screen), plugin.previousVersionNumber(),
                    failure.previousRemoved()));
        }

        if (update != null && !plugin.pendingLoad()) {

            String command = on("/catalog update " + key(plugin), server);

            row.append(Component.space()).append(Permitted.unless(command,
                    icon("↑", BRAND, from(command, screen),
                            "Download " + update.to() + " for the next restart" + replaces(plugin)),
                    Component.text("↑", BRAND).hoverEvent(HoverEvent.showText(
                            Component.text(update.to() + " available", TEXT)))));
        }

        // No remove button on Catalog's own row.
        if (!self) {
            row.append(Component.space()).append(icon("×", DANGER,
                    from(on("/catalog uninstall " + key(plugin), server), screen),
                    "Move " + plugin.displayName() + " to the trash"));
        }

        // One word for an update and a fresh install. The hover says which.
        if (plugin.awaitingRestart()) {
            row.append(Component.text("  restart", PENDING));
        } else if (failure != null) {
            row.append(Component.text("  did not enable", PENDING));
        } else if (plugin.isPinned()) {
            row.append(Component.text("  held", MUTED));
        }

        return row.build();
    }

    private static Component untrackedRow(InstalledJar jar, String server, String screen) {

        String shown = shownName(jar);

        Component hover = Component.text(shown, TEXT)
                .append(Component.newline())
                .append(Component.text(jar.fileName(), MUTED))
                .append(Component.newline())
                .append(Component.newline())
                .append(Component.text("Catalog is not managing this", MUTED));

        return line()
                .append(Component.text(INDENT))
                .append(Component.text(shown, MUTED).hoverEvent(HoverEvent.showText(hover)))
                .append(Component.space())
                .append(icon("+", BRAND, from(on("/catalog track " + quoted(jar.fileName()), server),
                        screen), "Track " + shown))
                .append(Component.text("  untracked", MUTED))
                .build();
    }

    private static Component name(TrackedPlugin plugin, String server, String screen) {

        Component info = Component.text(plugin.displayName(), TEXT)
                .append(Component.newline())
                .append(Component.text(plugin.versionNumber() == null ? "unknown version"
                        : plugin.versionNumber(), MUTED))
                .append(Component.text("  " + plugin.channel().apiName(), MUTED))
                .append(Component.newline())
                .append(Component.text(String.valueOf(plugin.fileName()), MUTED))
                .append(waiting(plugin));

        String command = on("/catalog info " + key(plugin), server);

        return Permitted.link(Component.text(plugin.displayName(), TEXT), from(command, screen),
                info.append(Component.newline()).append(Component.newline())
                        .append(explain("Open the plugin page", command)), info);
    }

    /**
     * Which kind of restart a plugin is waiting for.
     */
    private static Component waiting(TrackedPlugin plugin) {

        if (plugin.pendingRestart()) {
            return Component.newline()
                    .append(Component.text("update downloaded, applies on restart", PENDING));
        }

        if (plugin.pendingLoad()) {
            return Component.newline()
                    .append(Component.text("installed, loads on restart", PENDING));
        }

        return Component.empty();
    }

}
