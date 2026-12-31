package top.vulpine.catalog.command.screen;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.HoverEvent;
import top.vulpine.catalog.command.Commands;
import top.vulpine.catalog.command.navigation.Screen;
import top.vulpine.catalog.command.navigation.Trail;
import top.vulpine.catalog.command.permission.CommandPermissions;
import top.vulpine.catalog.command.permission.Permitted;
import top.vulpine.catalog.command.screen.widget.Pager;
import top.vulpine.catalog.modrinth.model.ModrinthProject;
import top.vulpine.catalog.network.model.Peer;
import top.vulpine.catalog.server.ServerState;
import top.vulpine.catalog.tracking.model.TrackedPlugin;
import top.vulpine.catalog.update.model.UpdateCandidate;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static top.vulpine.catalog.command.screen.widget.Palette.*;
import static top.vulpine.catalog.command.screen.widget.Widgets.*;

/**
 * Where a plugin is installed across the network.
 */
public final class ServersPage {

    /** How many servers one page shows. */
    private static final int SERVERS = 12;

    private ServersPage() {
    }

    /**
     * The button on a plugin's info page. The hover says where it is installed.
     *
     * @param self the name of this server
     * @param here the trail of the info page
     */
    public static Component serversButton(ModrinthProject project, List<Peer> peers, String self,
                                          String here) {

        TextComponent.Builder hover = Component.text()
                .append(Component.text(installedOn(project, peers), TEXT));

        for (Peer peer : ordered(peers, self)) {

            hover.append(Component.newline()).append(hoverRow(peer, project.id()));
        }

        String command = from("/catalog servers " + project.slug(), here);

        hover.append(Component.newline()).append(Component.newline())
                .append(explain("Manage it on each server", command));

        return button("Servers", command, BRAND, "").hoverEvent(HoverEvent.showText(hover.build()));
    }

    /**
     * A server in a hover with the version it has.
     */
    static Component hoverRow(Peer peer, String projectId) {

        TrackedPlugin plugin = find(peer.state(), projectId);
        UpdateCandidate update = update(peer.state(), projectId);

        return line()
                .append(Component.text("  " + peer.name() + "  ", TEXT))
                .append(Component.text(peer.state() == null ? "not compatible"
                        : plugin == null ? "not installed" : String.valueOf(plugin.versionNumber()), MUTED))
                .append(update == null ? Component.empty() : Component.text("  ↑ " + update.to(), BRAND))
                .append(peer.online() ? Component.empty() : Component.text("  offline", MUTED))
                .build();
    }

    /**
     * One row per server with what can be done to the plugin there.
     *
     * @param self  the name of this server
     * @param local what this server holds
     * @param from  the trail the page was opened from, or null when the command was typed
     */
    public static List<Component> servers(ModrinthProject project, List<Peer> peers, String self,
                                          ServerState local, String from, int page) {

        String key = project.slug();
        String here = Trail.within(new Screen.ServersScreen(key).token(), from);
        List<Peer> ordered = ordered(peers, self);
        Pager pager = Pager.of(ordered.size(), SERVERS, page);

        List<Component> out = new ArrayList<>();

        out.add(line()
                .append(title(project.title(), BRAND))
                .append(Component.text("  " + installedOn(project, peers), MUTED))
                .build());

        out.add(Component.empty());

        for (Peer peer : pager.slice(ordered)) {
            out.add(peer.name().equals(self) ? row(project, peer, local, null, here)
                    : row(project, peer, peer.state(), peer.name(), here));
        }

        out.add(Component.empty());
        out.add(pager.footer(List.of(backOrInfo(from, key, null)), "Previous", "Next",
                shown -> from("/catalog servers " + key + " --page " + shown, from)));

        return out;
    }

    /**
     * Whether a button's command can run on its server. An offline one takes no actions.
     */
    public static Predicate<String> offered(List<Peer> peers) {

        Set<String> offline = peers.stream().filter(peer -> !peer.online()).map(Peer::name)
                .collect(Collectors.toSet());

        return command -> !Commands.PERMISSIONS.acts(command)
                || !offline.contains(CommandPermissions.serverOf(command));
    }

    /**
     * @param state  what the server holds, or null when this Catalog cannot read it
     * @param server the server's name, or null for this one
     */
    private static Component row(ModrinthProject project, Peer peer, ServerState state, String server,
                                 String here) {

        TrackedPlugin plugin = find(state, project.id());

        // The tick shows when the plugin is installed there.
        TextComponent.Builder row = line()
                .append(Component.text(INDENT))
                .append(plugin == null ? Component.text("   ") : tick(plugin))
                .append(Component.text(peer.name(), server == null ? BRAND : TEXT));

        if (!peer.online()) {
            row.append(Component.text("  offline", MUTED));
        }

        for (Component part : actions(project, state, plugin, server, here)) {
            row.append(Component.space()).append(part);
        }

        return row.build();
    }

    private static List<Component> actions(ModrinthProject project, ServerState state, TrackedPlugin plugin,
                                           String server, String here) {

        if (state == null) {
            return List.of(Component.text("not compatible", MUTED));
        }

        String key = project.slug();
        String install = on("/catalog install " + key, server);
        String versions = from(on("/catalog versions " + key, server), here);
        Component choose = button("Versions", versions, MUTED, "The newest release, beta and alpha");

        if (plugin == null) {

            if (!state.target().runs(project.loaders(), project.gameVersions())) {
                return List.of(Component.text("not for this server", MUTED));
            }

            return List.of(button("Install", from(install, here), BRAND,
                    "Install it on " + (server == null ? "this server" : server)), choose);
        }

        List<Component> actions = new ArrayList<>();

        if (update(state, project.id()) != null && !plugin.pendingLoad()) {
            actions.add(button("Update", from(on("/catalog update " + key, server), here), BRAND,
                    "Download it for the next restart"));
        }

        actions.add(Permitted.unless(install,
                button("Switch", versions, MUTED, "Choose a different version"), choose));
        actions.add(button("Settings", from(on("/catalog settings " + key, server), here), MUTED,
                "Open the settings page"));

        if (!state.isSelf(plugin)) {
            actions.add(button("Remove", from(on("/catalog uninstall " + key, server), here), DANGER,
                    "Move to the trash"));
        }

        return actions;
    }

    /**
     * The tick that says it is installed. The hover holds the details.
     */
    private static Component tick(TrackedPlugin plugin) {

        TextComponent.Builder hover = Component.text()
                .append(Component.text(plugin.versionNumber() == null ? "unknown version"
                        : plugin.versionNumber(), TEXT))
                .append(Component.text("  " + plugin.channel().apiName(), MUTED));

        if (plugin.isPinned()) {
            hover.append(Component.newline()).append(Component.text("held", MUTED));
        }

        if (plugin.awaitingRestart()) {
            hover.append(Component.newline()).append(Component.text("waiting for a restart", PENDING));
        }

        return Component.text("✔ ", DONE).hoverEvent(HoverEvent.showText(hover.build()));
    }

    private static TrackedPlugin find(ServerState state, String projectId) {
        return state == null ? null : state.plugin(projectId);
    }

    private static UpdateCandidate update(ServerState state, String projectId) {
        return state == null ? null : state.updates().get(projectId);
    }

    private static String installedOn(ModrinthProject project, List<Peer> peers) {
        long installed = peers.stream().filter(peer -> find(peer.state(), project.id()) != null).count();
        return "on " + installed + " of " + peers.size() + " servers";
    }

    /**
     * This server first. The others keep their order.
     */
    public static List<Peer> ordered(List<Peer> peers, String self) {
        return peers.stream().sorted(Comparator.comparing(peer -> !peer.name().equals(self))).toList();
    }

}
