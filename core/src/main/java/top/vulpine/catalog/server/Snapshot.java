package top.vulpine.catalog.server;

import lombok.Builder;
import lombok.Getter;
import lombok.experimental.Accessors;
import top.vulpine.catalog.history.HistoryEntry;
import top.vulpine.catalog.jar.model.InstalledJar;
import top.vulpine.catalog.modrinth.model.ReleaseChannel;
import top.vulpine.catalog.tracking.EnableCheck;
import top.vulpine.catalog.tracking.model.TrackedPlugin;
import top.vulpine.catalog.trash.model.TrashEntry;
import top.vulpine.catalog.update.model.ServerTarget;
import top.vulpine.catalog.update.model.UpdateCandidate;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * The state of a server at one moment.
 *
 * <p>Published to the network and bound by field name. A change an older Catalog would misread
 * raises {@link top.vulpine.catalog.network.model.Inventory#PROTOCOL}.</p>
 */
@Getter
@Builder
@Accessors(fluent = true)
public final class Snapshot implements ServerState {

    private ServerTarget target;

    private String ownFileName;

    private List<TrackedPlugin> plugins;

    private Map<String, UpdateCandidate> updates;

    private Instant checkedAt;

    private String unreachable;

    private List<EnableCheck.Failure> failures;

    private Instant startedAt;

    private List<TrackedPlugin> applied;

    private List<TrackedPlugin> notApplied;

    private Map<String, String> autoUpdateFailures;

    private List<InstalledJar> untracked;

    private List<HistoryEntry> history;

    private List<TrashEntry> trash;

    private ReleaseChannel defaultChannel;

    private int defaultSoakMinutes;

    private int trashRetentionDays;

    // An older Catalog does not publish these.

    @Override
    public List<TrackedPlugin> applied() {
        return applied == null ? List.of() : applied;
    }

    @Override
    public List<TrackedPlugin> notApplied() {
        return notApplied == null ? List.of() : notApplied;
    }

    @Override
    public Map<String, String> autoUpdateFailures() {
        return autoUpdateFailures == null ? Map.of() : autoUpdateFailures;
    }

    /**
     * @return the server's state right now
     */
    public static Snapshot of(ServerState server) {
        return builder()
                .target(server.target())
                .ownFileName(server.ownFileName())
                .plugins(server.plugins())
                .updates(server.updates())
                .checkedAt(server.checkedAt())
                .unreachable(server.unreachable())
                .failures(server.failures())
                .startedAt(server.startedAt())
                .applied(server.applied())
                .notApplied(server.notApplied())
                .autoUpdateFailures(server.autoUpdateFailures())
                .untracked(server.untracked())
                .history(server.history())
                .trash(server.trash())
                .defaultChannel(server.defaultChannel())
                .defaultSoakMinutes(server.defaultSoakMinutes())
                .trashRetentionDays(server.trashRetentionDays())
                .build();
    }

}
