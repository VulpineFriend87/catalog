package top.vulpine.catalog.command.navigation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import top.vulpine.catalog.command.argument.ListFilter;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

@DisplayName("Screen")
class ScreenTest {

    @Test
    @DisplayName("every screen reads back from its token")
    void roundTrip() {

        List<Screen> screens = List.of(
                new Screen.ListScreen(EnumSet.noneOf(ListFilter.class)),
                new Screen.ListScreen(EnumSet.of(ListFilter.UPDATES, ListFilter.HELD)),
                new Screen.ListScreen(Set.of(), "all"),
                new Screen.ListScreen(EnumSet.of(ListFilter.HELD), "all"),
                new Screen.TrashScreen(),
                new Screen.ListScreen(Set.of(ListFilter.HELD), "folia and hub"),
                new Screen.InfoScreen("luckperms"),
                new Screen.InfoScreen("luckperms", "survival"),
                new Screen.SettingsScreen("luckperms"),
                new Screen.ChangeScreen("install", "luckperms", "abc"),
                new Screen.ChangeScreen("update", "luckperms", null));

        for (Screen screen : screens) {
            assertEquals(screen, Screen.parse(screen.token()), screen.token());
        }
    }

    @Test
    @DisplayName("a screen reopens with the command that opened it")
    void reopen() {
        assertEquals("/catalog list --updates", new Screen.ListScreen(Set.of(ListFilter.UPDATES)).reopen());
        assertEquals("/catalog on all list --held", new Screen.ListScreen(Set.of(ListFilter.HELD), "all").reopen());
        assertEquals("/catalog on folia and hub list", new Screen.ListScreen(Set.of(), "folia and hub").reopen());
        assertEquals("/catalog info luckperms", new Screen.InfoScreen("luckperms").reopen());
        assertEquals("/catalog on survival info luckperms", new Screen.InfoScreen("luckperms", "survival").reopen());
        assertEquals("/catalog install luckperms abc", new Screen.ChangeScreen("install", "luckperms", "abc").reopen());
    }

    @Test
    @DisplayName("a token that names no screen reads as nothing")
    void unknown() {
        assertNull(Screen.parse(null));
        assertNull(Screen.parse("listing"));
        assertNull(Screen.parse("-"));
    }

}
