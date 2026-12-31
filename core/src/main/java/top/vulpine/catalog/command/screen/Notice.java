package top.vulpine.catalog.command.screen;

import java.util.List;

/**
 * One fact the join message states and the plugins it is about.
 */
public record Notice(Kind kind, List<Plugin> plugins) {

    /**
     * @param places the servers it is true on
     */
    public record Plugin(String name, List<Place> places) {
    }

    /**
     * A plugin on one server.
     *
     * @param server   the server's name, or null while the network is off
     * @param detail   the builds involved for the hover, or null
     * @param reason   why it did not happen for the hover, or null
     * @param rollback how to undo it, or null when there is nothing to return to
     */
    public record Place(String server, String detail, String reason, Rollback rollback) {
    }

    /**
     * @param command the command that rolls it back
     * @param to      the build it returns to
     * @param gone    whether that build was removed from Modrinth
     */
    public record Rollback(String command, String to, boolean gone) {
    }

    /**
     * In order of urgency.
     */
    public enum Kind {
        DID_NOT_ENABLE,
        DID_NOT_APPLY,
        AUTO_UPDATE_FAILED,
        APPLIED,
        WAITING,
        AVAILABLE
    }

}
