package top.vulpine.catalog.update;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import top.vulpine.catalog.history.History;
import top.vulpine.catalog.platform.FakePlatform;
import top.vulpine.catalog.tracking.TrackingStore;
import top.vulpine.catalog.tracking.model.TrackedPlugin;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class UpdatesTest {

    @TempDir
    Path directory;

    private TrackingStore store;

    @BeforeEach
    void setUp() throws Exception {

        store = new TrackingStore(directory.resolve("tracked.json"));
        store.load();

        TrackedPlugin plugin = new TrackedPlugin();
        plugin.projectId("P7dR8mSH");
        plugin.name("LuckPerms");
        plugin.versionId("old");
        plugin.autoUpdate(true);
        plugin.datePublished(Instant.now().minusSeconds(86_400));

        store.put(plugin);
    }

    private History history() {
        return new History(directory.resolve("history.json"));
    }

    @Test
    @DisplayName("no automatic update has failed before a check has run")
    void nothingFailedInitially() {

        Updates updates = new Updates(new FakePlatform(directory), null, store, null, () -> 0,
                version -> List.of(), missing -> missing, history(), () -> true);

        assertTrue(updates.failures().isEmpty());
    }

}
