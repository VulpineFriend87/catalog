package top.vulpine.catalog.paper;

import net.kyori.adventure.text.Component;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import top.vulpine.catalog.platform.Viewer;

import java.util.List;
import java.util.Locale;

/**
 * The {@link Viewer} of a Bukkit command sender.
 */
public final class PaperViewer implements Viewer {

    private static final String ROOT = "catalog";

    private final CommandSender sender;

    public PaperViewer(CommandSender sender) {
        this.sender = sender;
    }

    @Override
    public String name() {
        return sender.getName();
    }

    @Override
    public boolean isPlayer() {
        return sender instanceof Player;
    }

    @Override
    public void send(Component line) {
        sender.sendMessage(line);
    }

    /**
     * The most specific node that is set decides. {@code catalog.admin} grants what none decides.
     */
    @Override
    public boolean has(String base) {

        String node = node(base);

        for (String name = node; !name.isEmpty(); name = name.substring(0, Math.max(name.lastIndexOf('.'), 0))) {
            for (String set : List.of(name, name + ".*")) {
                if (sender.isPermissionSet(set)) {
                    return sender.hasPermission(set);
                }
            }
        }

        return sender.hasPermission(node) || sender.hasPermission(ROOT + ".admin");
    }

    @Override
    public boolean hasAny(String base) {

        String prefix = node(base) + ".";

        return has(base) || sender.getEffectivePermissions().stream()
                .anyMatch(granted -> granted.getValue() && granted.getPermission().startsWith(prefix));
    }

    private static String node(String base) {
        return ROOT + "." + base.toLowerCase(Locale.ROOT);
    }

}
