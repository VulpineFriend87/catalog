package top.vulpine.catalog.paper;

import com.destroystokyo.paper.event.server.AsyncTabCompleteEvent;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.ComponentLike;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.jetbrains.annotations.NotNull;
import revxrsal.commands.Lamp;
import revxrsal.commands.bukkit.actor.BukkitCommandActor;
import top.vulpine.catalog.command.Commands;
import top.vulpine.catalog.command.argument.ChosenServers;

import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Completes one word at a time after {@code /catalog on folia and}. Brigadier would replace the rest
 * of the line.
 */
public final class ServerCompletion implements Listener {

    private static final Pattern SEVERAL = Pattern.compile("/?(?:catalog:)?((?:"
            + String.join("|", Commands.ROOTS) + ") on \\S+ " + ChosenServers.AND + " .*)");

    private final Lamp<BukkitCommandActor> lamp;

    public ServerCompletion(Lamp<BukkitCommandActor> lamp) {
        this.lamp = lamp;
    }

    @EventHandler
    public void onComplete(AsyncTabCompleteEvent event) {

        Matcher matcher = SEVERAL.matcher(event.getBuffer());

        if (!matcher.matches()) {
            return;
        }

        event.setCompletions(lamp.autoCompleter()
                .complete(new Completing(event.getSender(), lamp), matcher.group(1)));
        event.setHandled(true);
    }

    /**
     * Whoever is typing the line.
     */
    private record Completing(CommandSender sender, Lamp<BukkitCommandActor> lamp) implements BukkitCommandActor {

        @Override
        public @NotNull UUID uniqueId() {
            return sender instanceof Entity entity ? entity.getUniqueId() : new UUID(0, 0);
        }

        @Override
        public void reply(@NotNull ComponentLike message) {
            sender.sendMessage(message.asComponent());
        }

        @Override
        public @NotNull Optional<Audience> audience() {
            return Optional.of(sender);
        }

    }

}
