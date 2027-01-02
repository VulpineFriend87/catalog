package top.vulpine.catalog.server;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.experimental.Accessors;
import top.vulpine.catalog.history.Event;
import top.vulpine.catalog.modrinth.model.ReleaseChannel;

import java.util.List;

/**
 * An action of {@link Server} as it is sent to another server.
 *
 * <p>Bound by field name. A change an older Catalog would misread raises
 * {@link top.vulpine.catalog.network.model.Inventory#PROTOCOL}.</p>
 */
@Getter
@Builder
@Accessors(fluent = true)
public final class Action {

    /** Null when it was sent by a Catalog with more kinds than this one. */
    private Kind kind;

    /** Who asked for it, or null when the history does not record it. */
    private String by;

    private String projectId;

    /** The build to stage. */
    private String versionId;

    /** How a staged build is recorded. */
    private Event as;

    private List<Build> builds;

    /** The stored name of a removal. */
    private String storedAs;

    /** The jar to track. */
    private String fileName;

    private ReleaseChannel channel;

    private boolean on;

    private int minutes;

    /**
     * What a server can be asked to do.
     */
    public enum Kind {
        REFRESH_UPDATES,
        STAGE,
        CANCEL_UPDATE,
        INSTALL,
        UNINSTALL,
        RESTORE,
        DISCARD_TRASHED,
        EMPTY_TRASH,
        SET_CHANNEL,
        SET_AUTO_UPDATE,
        SET_SOAK,
        SET_HELD,
        UNTRACK,
        TRACK
    }

    /**
     * A build to install.
     */
    @Getter
    @AllArgsConstructor
    @Accessors(fluent = true)
    public static final class Build {

        private final String versionId;

        private final ReleaseChannel channel;

        /** False when another plugin requires it. */
        private final boolean explicit;

        /** The title of the plugin that requires it, or null. */
        private final String requiredBy;

    }

}
