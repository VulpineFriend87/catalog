package top.vulpine.catalog.paper;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;

/**
 * A word of the tree sent to a player.
 *
 * <p>Brigadier's own words are equal when only their redirect differs. Minecraft then sends one of
 * them for both.</p>
 */
final class ServerWord<S> extends LiteralCommandNode<S> {

    /**
     * @param command what makes the client accept a line that ends here, or null
     * @param next    the node whose children follow, or null for its own
     */
    ServerWord(String word, Command<S> command, CommandNode<S> next) {
        super(word, command, source -> true, next, null, false);
    }

    @Override
    public boolean equals(Object other) {
        return this == other;
    }

    @Override
    public int hashCode() {
        return System.identityHashCode(this);
    }

}
