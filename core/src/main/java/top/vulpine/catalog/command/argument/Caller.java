package top.vulpine.catalog.command.argument;

import top.vulpine.catalog.platform.Viewer;

/**
 * Who ran a command and the server it is about.
 *
 * <p>Always a command's first parameter. An annotation on it makes Lamp ask for the server in every
 * path.</p>
 *
 * @param server the name after {@code on}, or null for this server
 */
public record Caller(Viewer viewer, String server) {
}
