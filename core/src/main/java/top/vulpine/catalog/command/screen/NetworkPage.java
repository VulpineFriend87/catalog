package top.vulpine.catalog.command.screen;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.HoverEvent;
import top.vulpine.catalog.Catalog;
import top.vulpine.catalog.command.permission.Permitted;
import top.vulpine.catalog.network.model.Inventory;
import top.vulpine.catalog.network.model.Peer;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static top.vulpine.catalog.command.screen.widget.Format.*;
import static top.vulpine.catalog.command.screen.widget.Palette.*;
import static top.vulpine.catalog.command.screen.widget.Widgets.*;

/**
 * The state of the network and the servers on it.
 */
public final class NetworkPage {

    private NetworkPage() {
    }

    /**
     * How the connection and every server are doing.
     *
     * @param ping    how long Redis took to answer, or null when it did not
     * @param self    this server's name
     * @param catalog the Catalog version this server runs
     */
    public static List<Component> network(Duration ping, List<Peer> peers, String self, String catalog) {

        List<Component> out = new ArrayList<>();

        out.add(line()
                .append(title("Catalog", BRAND))
                .append(Component.text("  network", MUTED))
                .build());

        TextComponent.Builder redis = line().append(Component.text(INDENT + "Redis  ", MUTED));

        if (ping == null) {
            redis.append(Component.text("disconnected", DANGER));
        } else {
            redis.append(Component.text("connected", DONE))
                    .append(Component.text("  " + ping.toMillis() + " ms", MUTED));
        }

        out.add(redis.build());
        out.add(Component.empty());

        for (Peer peer : peers) {
            out.add(auditRow(peer, peer.name().equals(self), catalog));
        }

        out.add(Component.empty());
        out.add(buttons(List.of(button("Plugins", "/catalog list", MUTED, "Back to the plugin list"),
                button("All plugins", on("/catalog list", Catalog.EVERY_SERVER), MUTED,
                        "The plugins on every server"))));

        return out;
    }

    private static Component auditRow(Peer peer, boolean self, String catalog) {

        Inventory inventory = peer.inventory();
        int updates = peer.updates();

        TextComponent.Builder row = line()
                .append(Component.text(INDENT))
                .append(name(peer, self))
                .append(peer.online()
                        ? Component.text("  online", DONE)
                        : Component.text("  offline " + ago(inventory.publishedAt()), MUTED))
                .append(Component.text("  " + platform(inventory), MUTED));

        if (updates > 0) {
            row.append(Component.text("  " + updates + (updates == 1 ? " update" : " updates"), BRAND));
        }

        if (inventory.catalog() != null && !inventory.catalog().equals(catalog)) {
            row.append(Component.text("  Catalog " + inventory.catalog(), PENDING)
                    .hoverEvent(HoverEvent.showText(Component.text("This server runs Catalog " + catalog
                            + (peer.state() == null ? ", not compatible with it" : ""), TEXT))));
        }

        return row.build();
    }

    /**
     * A server's name. A click opens the server when its state can be read.
     */
    private static Component name(Peer peer, boolean self) {

        Component name = Component.text(peer.name(), self ? BRAND : TEXT);
        Component details = details(peer);

        if (peer.state() == null) {
            return name.hoverEvent(HoverEvent.showText(details));
        }

        String command = on("/catalog list", self ? null : peer.name());

        return Permitted.link(name, command, details.append(Component.newline()).append(Component.newline())
                .append(explain("Show " + peer.name(), command)), details);
    }

    /**
     * The hover of a server's name.
     */
    private static Component details(Peer peer) {

        Inventory inventory = peer.inventory();

        return Component.text(peer.name(), TEXT)
                .append(Component.newline())
                .append(Component.text(platform(inventory), MUTED))
                .append(Component.newline())
                .append(Component.text("Catalog " + inventory.catalog(), MUTED))
                .append(Component.newline())
                .append(Component.text((peer.state() == null ? "" : peer.state().plugins().size() + " plugins, ")
                        + "published " + ago(inventory.publishedAt()), MUTED));
    }

    private static String platform(Inventory inventory) {
        return inventory.platform()
                + (inventory.serverVersion() == null ? "" : " " + inventory.serverVersion());
    }

}
