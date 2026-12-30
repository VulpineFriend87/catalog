package top.vulpine.catalog.command.service;

import top.vulpine.catalog.modrinth.Projects;
import top.vulpine.catalog.server.ServerState;

/**
 * The services commands use on one server.
 *
 * @param server the server's name, or null for this one
 */
public record Scope(String server, ServerState state, Projects projects, Lookup lookup, Screens screens) {
}
