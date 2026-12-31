package top.vulpine.catalog.command.service;

import lombok.Getter;
import lombok.experimental.Accessors;
import top.vulpine.catalog.Catalog;
import top.vulpine.catalog.command.screen.widget.Widgets;
import top.vulpine.catalog.modrinth.Projects;
import top.vulpine.catalog.server.Server;

import java.time.Instant;

/**
 * The services commands use on one server.
 */
@Getter
@Accessors(fluent = true)
public final class Scope {

    /** The server's name, or null for this one. */
    private final String name;

    /** When the server last published itself, or null while it is online. */
    private final Instant lastSeen;

    private final Server server;

    private final Projects projects;

    private final Lookup lookup;

    private final Screens screens;

    private final Redraw redraw;

    private final Installs installs;

    /**
     * @param name     the server's name, or null for this one
     * @param lastSeen when an offline server last published itself, or null while it is online
     */
    Scope(Catalog catalog, Confirmations confirmations, String name, Instant lastSeen, Server server,
          Projects projects) {
        this.name = name;
        this.lastSeen = lastSeen;
        this.server = server;
        this.projects = projects;
        this.lookup = new Lookup(server, projects, catalog.getModrinth());
        this.screens = new Screens(catalog, name, lastSeen, server, projects, confirmations, lookup);
        this.redraw = new Redraw(lookup, screens, this::installs);
        this.installs = new Installs(name, server, projects, confirmations, lookup, screens, redraw);
    }

    /**
     * @param command a {@code /catalog} command for this server
     * @return the same command for the server of this scope
     */
    public String on(String command) {
        return Widgets.on(command, name);
    }

}
