package top.vulpine.catalog.command.screen;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * What the rows of a join notice say in their hover.
 */
@DisplayName("JoinNotice")
class JoinNoticeTest {

    private static String hover(boolean network, Notice.Kind kind, Notice.Plugin plugin) {

        Component row = JoinNotice.notice(List.of(new Notice(kind, List.of(plugin))), false, network, false).get(1);
        // The first child is the indent.
        return PlainTextComponentSerializer.plainText()
                .serialize((Component) row.children().get(1).hoverEvent().value());
    }

    @Test
    @DisplayName("on a network each server has its own line")
    void network() {

        assertEquals("""
                Not updated automatically

                ViaVersion
                  paper  5.0 → 5.1
                    Reason: timed out
                  folia  5.0 → 5.1
                  hub  5.0 → 5.1
                  and 1 more

                Open the plugin list
                /catalog on all list --updates""",
                hover(true, Notice.Kind.AUTO_UPDATE_FAILED, new Notice.Plugin("ViaVersion", List.of(
                        new Notice.Place("paper", "5.0 → 5.1", "timed out", null),
                        new Notice.Place("folia", "5.0 → 5.1", null, null),
                        new Notice.Place("hub", "5.0 → 5.1", null, null),
                        new Notice.Place("proxy", "5.0 → 5.1", null, null)))));
    }

    @Test
    @DisplayName("about one server the builds follow the plugin")
    void alone() {

        assertEquals("""
                Not enabled by the server after the last restart

                Chunky  1.4 → 1.5
                  Reason: Unsupported API version

                Open the history
                /catalog history --event failed""",
                hover(false, Notice.Kind.DID_NOT_ENABLE, new Notice.Plugin("Chunky", List.of(
                        new Notice.Place(null, "1.4 → 1.5", "Unsupported API version", null)))));
    }

}
