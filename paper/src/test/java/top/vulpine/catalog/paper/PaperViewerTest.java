package top.vulpine.catalog.paper;

import org.bukkit.command.CommandSender;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("PaperViewer")
class PaperViewerTest {

    /**
     * @param op  whether it holds every permission that is not set
     * @param set the permissions that are set
     */
    private static PaperViewer viewer(boolean op, Map<String, Boolean> set) {

        CommandSender[] self = new CommandSender[1];

        self[0] = (CommandSender) Proxy.newProxyInstance(CommandSender.class.getClassLoader(),
                new Class<?>[]{CommandSender.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "isPermissionSet" -> set.containsKey((String) args[0]);
                    case "hasPermission" -> set.getOrDefault((String) args[0], op);
                    case "getEffectivePermissions" -> set.entrySet().stream()
                            .map(entry -> new PermissionAttachmentInfo(self[0], entry.getKey(), null, entry.getValue()))
                            .collect(Collectors.toSet());
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        return new PaperViewer(self[0]);
    }

    @Test
    @DisplayName("a node grants the ones below it and nothing else")
    void below() {

        PaperViewer viewer = viewer(false, Map.of("catalog.on.folia", true));

        assertTrue(viewer.has("on.folia.list"));
        assertFalse(viewer.has("on.folia-2.list"));
        assertFalse(viewer.has("on.proxy.list"));
        assertFalse(viewer.has("command.list"));
        assertTrue(viewer.hasAny("on"));
        assertFalse(viewer.hasAny("command"));

        PaperViewer lister = viewer(false, Map.of("catalog.on.folia.list", true));

        assertTrue(lister.has("on.folia.list"));
        assertFalse(lister.has("on.folia"));
        assertFalse(lister.has("on.folia.trash"));
        assertTrue(lister.hasAny("on.folia"));
    }

    @Test
    @DisplayName("the most specific node wins")
    void specific() {

        PaperViewer viewer = viewer(false, Map.of("catalog.on.*", true, "catalog.on.proxy", false,
                "catalog.on.folia.trash", false, "catalog.on.proxy.list", true));

        assertTrue(viewer.has("on.folia.list"));
        assertFalse(viewer.has("on.folia.trash"));
        assertTrue(viewer.has("on.proxy.list"));
        assertFalse(viewer.has("on.proxy.trash"));
    }

    @Test
    @DisplayName("admins and operators hold what nothing denies")
    void admins() {

        for (PaperViewer viewer : new PaperViewer[]{viewer(true, Map.of("catalog.on.proxy", false)),
                viewer(false, Map.of("catalog.admin", true, "catalog.on.proxy", false))}) {
            assertTrue(viewer.has("command.list"));
            assertTrue(viewer.has("on.folia.list"));
            assertFalse(viewer.has("on.proxy.list"));
        }

        assertFalse(viewer(false, Map.of()).hasAny("command"));
    }

}
