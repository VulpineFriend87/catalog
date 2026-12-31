package top.vulpine.catalog.command.screen;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import top.vulpine.catalog.command.Commands;
import top.vulpine.catalog.command.navigation.ClickContext;
import top.vulpine.catalog.command.navigation.Screen;
import top.vulpine.catalog.command.screen.widget.Widgets;
import top.vulpine.catalog.json.Json;
import top.vulpine.catalog.modrinth.model.ModrinthProject;
import top.vulpine.catalog.network.model.Peer;
import top.vulpine.catalog.platform.Viewer;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("ServersPage")
class ServersPageTest {

    private static final ModrinthProject LUCKPERMS = Json.gson().fromJson("""
            {"id": "Vebnzrzj", "slug": "luckperms", "title": "LuckPerms",
             "loaders": ["paper"], "game_versions": ["1.21.4"]}""", ModrinthProject.class);

    private static Peer peer(String name, boolean online, int protocol, boolean holdsIt) {

        try (InputStream in = ServersPageTest.class.getResourceAsStream("/inventory-protocol-1.json")) {

            JsonObject json = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonObject();

            json.addProperty("server", name);
            json.addProperty("protocol", protocol);

            if (!holdsIt) {
                json.getAsJsonObject("state").getAsJsonArray("plugins").remove(0);
            }

            return Peer.of(name, online, json.toString());

        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The page as a viewer that may do everything reads it in the console.
     */
    private static String shown(ModrinthProject project, List<Peer> peers) {
        return ServersPage.servers(project, peers, "lobby", peers.get(1).state(), null, 1).stream()
                .map(line -> Commands.PERMISSIONS.shown(new EveryNode(), line, ServersPage.offered(peers)))
                .map(PlainTextComponentSerializer.plainText()::serialize)
                .collect(Collectors.joining("\n"));
    }

    @Test
    @DisplayName("lists every server and offers no actions on an offline one")
    void rows() {

        String shown = shown(LUCKPERMS, List.of(peer("creative", false, 1, true), peer("lobby", true, 1, true),
                peer("newer", true, 2, true), peer("survival", true, 1, false)));

        assertEquals("""
                LuckPerms  on 2 of 4 servers

                  ✔ lobby [/catalog update luckperms] [/catalog versions luckperms] \
                [/catalog settings luckperms] [/catalog uninstall luckperms]
                  ✔ creative  offline [/catalog on creative versions luckperms] \
                [/catalog on creative settings luckperms]
                     newer not compatible
                     survival [/catalog on survival install luckperms] \
                [/catalog on survival versions luckperms]

                  [/catalog info luckperms]""", shown);
    }

    @Test
    @DisplayName("a plugin for another platform is not offered")
    void otherPlatform() {

        ModrinthProject velocity = Json.gson().fromJson("""
                {"id": "other", "slug": "other", "title": "Other", "loaders": ["velocity"],
                 "game_versions": ["1.21.4"]}""", ModrinthProject.class);

        String shown = shown(velocity, List.of(peer("creative", true, 1, true), peer("lobby", true, 1, true)));

        assertTrue(shown.contains("creative not for this server"), shown);
    }

    @Test
    @DisplayName("Back leads to the servers page from another server's settings")
    void back() {

        assertTrue(Widgets.backTo("servers:luckperms", "/catalog info luckperms", "survival")
                .endsWith("/catalog servers luckperms"));
        assertTrue(Widgets.backTo("list", "/catalog info luckperms", "survival")
                .endsWith("/catalog on survival list"));
    }

    @Test
    @DisplayName("Back leads to the info page of the server it was opened from")
    void backToInfo() {

        List<Peer> peers = List.of(peer("creative", true, 1, true), peer("lobby", true, 1, true));

        for (String server : new String[]{null, "creative"}) {

            String info = Widgets.on("/catalog info luckperms", server);
            String here = new Screen.InfoScreen("luckperms", server).token();

            String opened = clicks(ServersPage.serversButton(LUCKPERMS, peers, "lobby", here)).get(0);
            assertEquals("/catalog servers luckperms", ClickContext.strip(opened));

            List<String> page = page(peers, trail(opened));
            assertEquals(info, ClickContext.strip(page.get(page.size() - 1)));

            // Through a row's settings and back.
            for (String row : List.of("/catalog settings luckperms", "/catalog on creative settings luckperms")) {

                String settings = page.stream().filter(one -> ClickContext.strip(one).equals(row)).findFirst()
                        .orElseThrow();
                String back = Widgets.backTo(trail(settings), "", row.contains(" on ") ? "creative" : null);
                assertEquals("/catalog servers luckperms", ClickContext.strip(back));

                List<String> again = page(peers, trail(back));
                assertEquals(info, ClickContext.strip(again.get(again.size() - 1)));
            }
        }
    }

    /**
     * The commands behind the page's buttons with Back last.
     */
    private static List<String> page(List<Peer> peers, String from) {
        return ServersPage.servers(LUCKPERMS, peers, "lobby", peers.get(1).state(), from, 1).stream()
                .flatMap(line -> clicks(line).stream()).toList();
    }

    private static List<String> clicks(Component component) {

        List<String> found = new ArrayList<>();

        if (component.clickEvent() != null) {
            found.add(component.clickEvent().value());
        }

        component.children().forEach(child -> found.addAll(clicks(child)));
        return found;
    }

    /**
     * What a button carries to the screen it opens.
     */
    private static String trail(String click) {
        return click.substring(ClickContext.CLICK.length()).split(" ")[0];
    }

    private static final class EveryNode implements Viewer {

        @Override
        public String name() {
            return "CONSOLE";
        }

        @Override
        public boolean isPlayer() {
            return false;
        }

        @Override
        public void send(Component line) {
        }

        @Override
        public boolean has(String node) {
            return true;
        }

        @Override
        public boolean hasAny(String node) {
            return true;
        }

    }

}
