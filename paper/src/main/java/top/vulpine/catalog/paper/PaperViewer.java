package top.vulpine.catalog.paper;

import net.kyori.adventure.text.Component;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachmentInfo;
import top.vulpine.catalog.platform.Viewer;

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

    @Override
    public boolean has(String base) {

        if (sender.hasPermission(ROOT + ".admin") || sender.hasPermission(ROOT + ".*")) {
            return true;
        }

        String node = ROOT + "." + base.toLowerCase(java.util.Locale.ROOT);

        if (sender.hasPermission(node) || sender.hasPermission(node + ".*")) {
            return true;
        }

        String prefix = node + ".";

        for (PermissionAttachmentInfo granted : sender.getEffectivePermissions()) {
            if (granted.getValue() && granted.getPermission().startsWith(prefix)) {
                return true;
            }
        }

        return false;
    }

}
