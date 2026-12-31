package top.vulpine.catalog.paper;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import top.vulpine.catalog.command.service.JoinNews;

/**
 * Tells staff about updates when they join.
 */
public final class JoinNotifier implements Listener {

    private final JoinNews news;

    public JoinNotifier(JoinNews news) {
        this.news = news;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {

        Player player = event.getPlayer();
        news.greet(new PaperViewer(player), player::isOnline);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        news.left(event.getPlayer().getName());
    }

}
