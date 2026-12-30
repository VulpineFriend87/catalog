package top.vulpine.catalog.velocity;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;
import net.kyori.adventure.text.Component;
import top.vulpine.catalog.command.permission.CommandPermissions;
import top.vulpine.catalog.platform.Viewer;

import java.util.Locale;

/**
 * The {@link Viewer} of a Velocity command source.
 */
public final class VelocityViewer implements Viewer {

    private static final String ROOT = "catalog";

    private final CommandSource source;

    public VelocityViewer(CommandSource source) {
        this.source = source;
    }

    @Override
    public String name() {
        return source instanceof Player player ? player.getUsername() : "CONSOLE";
    }

    @Override
    public boolean isPlayer() {
        return source instanceof Player;
    }

    @Override
    public void send(Component line) {
        source.sendMessage(line);
    }

    @Override
    public boolean has(String base) {

        String node = base.toLowerCase(Locale.ROOT);

        // A player's /catalog goes to the backend. On the proxy only the console runs commands.
        if (isPlayer() && (node.startsWith(CommandPermissions.ANY) || node.startsWith(CommandPermissions.REMOTE))) {
            return false;
        }

        return source.hasPermission(ROOT + ".admin") || source.hasPermission(ROOT + ".*")
                || source.hasPermission(ROOT + "." + node);
    }

    /**
     * Velocity cannot list permissions. The console holds them all.
     */
    @Override
    public boolean hasAny(String base) {
        return has(base);
    }

}
