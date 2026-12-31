package top.vulpine.catalog.command.permission;

import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import top.vulpine.catalog.command.Commands;
import top.vulpine.catalog.platform.Viewer;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("CommandPermissions")
class CommandPermissionsTest {

    private static final CommandPermissions PERMISSIONS = Commands.PERMISSIONS;

    @Test
    @DisplayName("a subcommand needs the node on its method")
    void subcommandNode() {
        assertEquals("command.install", PERMISSIONS.nodeFor("/catalog install luckperms"));
        assertEquals("command.list", PERMISSIONS.nodeFor("/catalog list --updates"));
        assertEquals("command.history", PERMISSIONS.nodeFor("/catalog history --event failed"));
    }

    @Test
    @DisplayName("the longest subcommand wins")
    void longestSubcommand() {
        assertEquals("command.trash", PERMISSIONS.nodeFor("/catalog trash restore 123-LuckPerms.jar"));
        assertEquals("command.trash", PERMISSIONS.nodeFor("/catalog trash"));
    }

    @Test
    @DisplayName("about and help need any command node")
    void anyNode() {
        assertEquals(CommandPermissions.ANY, PERMISSIONS.nodeFor("/catalog"));
        assertEquals(CommandPermissions.ANY, PERMISSIONS.nodeFor("/catalog help"));
    }

    @Test
    @DisplayName("aliases and button wrappers resolve to the same node")
    void aliasesAndWrappers() {
        assertEquals("command.uninstall", PERMISSIONS.nodeFor("/ctlg uninstall luckperms"));
        assertEquals("command.uninstall",
                PERMISSIONS.nodeFor("/catalog-do info:luckperms /catalog uninstall luckperms"));
    }

    @Test
    @DisplayName("another plugin's command needs nothing from Catalog")
    void foreignCommand() {
        assertNull(PERMISSIONS.nodeFor("/plugins"));
    }

    @Test
    @DisplayName("a command on another server needs its own node and has to run there")
    void onAnotherServer() {

        Viewer reader = new Viewer() {

            @Override
            public String name() {
                return "reader";
            }

            @Override
            public boolean isPlayer() {
                return true;
            }

            @Override
            public void send(Component line) {
            }

            @Override
            public boolean has(String node) {
                return Set.of("command.uninstall", "command.trash", "on.survival.info", "on.survival.uninstall",
                        "on.creative.list").contains(node);
            }

            @Override
            public boolean hasAny(String node) {
                return true;
            }
        };

        assertTrue(PERMISSIONS.allows(reader, "/catalog on survival info luckperms"));
        assertFalse(PERMISSIONS.allows(reader, "/catalog on survival trash"));
        assertTrue(PERMISSIONS.allows(reader, "/catalog uninstall luckperms"));
        assertTrue(PERMISSIONS.allows(reader, "/catalog on survival uninstall luckperms"));
        assertFalse(PERMISSIONS.allows(reader, "/catalog on creative uninstall luckperms"));
        assertFalse(PERMISSIONS.allows(reader, "/catalog on survival reload"));

        assertFalse(PERMISSIONS.allows(reader, "/catalog info luckperms"));
        assertFalse(PERMISSIONS.allows(reader, "/catalog on creative info luckperms"));
        assertTrue(PERMISSIONS.allows(reader, "/catalog on creative"));
        assertFalse(PERMISSIONS.allows(reader, "/catalog on survival"));
    }

    @Test
    @DisplayName("knows which commands change a server and which server that is")
    void acting() {

        assertTrue(PERMISSIONS.acts("/catalog uninstall luckperms"));
        assertTrue(PERMISSIONS.acts("/catalog on survival uninstall luckperms"));
        assertTrue(PERMISSIONS.acts("/catalog on survival trash delete all"));
        assertFalse(PERMISSIONS.acts("/catalog on survival trash --page 2"));
        assertFalse(PERMISSIONS.acts("/catalog on survival"));
        assertFalse(PERMISSIONS.acts("/catalog info luckperms"));

        assertEquals("survival", CommandPermissions.serverOf("/catalog on survival list"));
        assertNull(CommandPermissions.serverOf("/catalog list"));
    }

    @Test
    @DisplayName("every subcommand has a node")
    void everySubcommandCovered() {

        for (String sub : Set.of("list", "info", "search", "install", "versions", "reload",
                "settings", "auto", "soak", "channel", "update", "history", "cancel", "uninstall",
                "trash", "untrack", "track", "hold", "unhold", "network", "servers")) {
            assertTrue(PERMISSIONS.nodeFor("/catalog " + sub) != null
                    && !PERMISSIONS.nodeFor("/catalog " + sub).equals(CommandPermissions.ANY), sub);
        }
    }

}
