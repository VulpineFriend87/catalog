package top.vulpine.catalog.command.argument;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * A line that starts with several servers.
 *
 * @param servers each server once in the order it was typed
 * @param command what follows them
 * @param asks    whether the line ends where a server goes. The last word is then not in {@code servers}.
 */
public record SeveralLine(List<String> servers, String command, boolean asks) {

    /**
     * @param first the server before the first {@code and}
     * @param rest  what follows that {@code and}
     */
    public static SeveralLine read(String first, String rest) {
        SeveralLine line = typed(first, rest);
        // The last word is a server once the line is sent.
        return line.asks() ? typed(first, rest.trim() + " ") : line;
    }

    /**
     * Reads a line that is still being typed. Its last word is not finished.
     */
    static SeveralLine typed(String first, String rest) {

        String[] words = rest.split(" ", -1);
        int last = words.length - 1;

        Collection<String> servers = new LinkedHashSet<>(List.of(first));
        int at = 0;

        while (at < last) {

            servers.add(words[at++]);

            if (!words[at].equals(ChosenServers.AND) || at == last) {
                return new SeveralLine(new ArrayList<>(servers),
                        String.join(" ", List.of(words).subList(at, words.length)), false);
            }

            at++;
        }

        return new SeveralLine(new ArrayList<>(servers), "", true);
    }

    /**
     * @return the command that runs what follows the servers on another one
     */
    public String on(String server) {
        return "/catalog on " + server + (command.isEmpty() ? "" : " " + command);
    }

}
