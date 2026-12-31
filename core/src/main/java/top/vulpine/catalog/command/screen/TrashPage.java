package top.vulpine.catalog.command.screen;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.HoverEvent;
import top.vulpine.catalog.command.navigation.Press;
import top.vulpine.catalog.command.navigation.Screen;
import top.vulpine.catalog.command.screen.widget.Pager;
import top.vulpine.catalog.trash.model.TrashEntry;

import java.util.ArrayList;
import java.util.List;

import static top.vulpine.catalog.command.screen.widget.Format.*;
import static top.vulpine.catalog.command.screen.widget.Palette.*;
import static top.vulpine.catalog.command.screen.widget.Widgets.*;

/**
 * The trash.
 */
public final class TrashPage {

    /** How many removals one page of the trash shows. */
    private static final int BIN = 10;

    private TrashPage() {
    }

    /**
     * What has been removed and can still be restored.
     *
     * <p>Newest removal first.</p>
     *
     * @param server    the server the trash belongs to, or null for this one
     * @param networked whether this server is on a network
     */
    public static List<Component> trash(List<TrashEntry> entries, int retentionDays, int page,
                                        String server, boolean networked) {

        Pager pager = Pager.of(entries.size(), BIN, page);

        List<Component> out = new ArrayList<>();

        out.add(head("Trash", server)
                .append(Component.text("  " + entries.size(), TEXT))
                .append(Component.text(" removed", MUTED))
                .build());

        if (entries.isEmpty()) {
            out.add(Component.empty());
            out.add(Component.text(INDENT + "Nothing has been removed", MUTED));
            return out;
        }

        out.add(Component.text(INDENT + (retentionDays > 0
                ? "Deleted after " + retentionDays + " days."
                : "Kept until you delete them."), MUTED));

        out.add(Component.empty());

        for (TrashEntry entry : pager.slice(entries)) {
            out.add(trashRow(entry, server));
        }

        out.add(Component.empty());

        List<Component> row = new ArrayList<>();

        row.add(button("Empty", from(on("/catalog trash delete all", server), new Screen.TrashScreen().token()),
                DANGER, "Delete everything in the trash"));
        row.add(button("Plugins", on("/catalog list", server), MUTED, "Back to the plugin list"));

        if (networked) {
            row.add(networkButton());
        }

        out.add(pager.footer(row, "Newer", "Older", shown -> on("/catalog trash --page " + shown, server)));

        return out;
    }

    /**
     * @param server the server the trash belongs to, or null for this one
     */
    private static Component trashRow(TrashEntry entry, String server) {

        Component hover = Component.text(entry.displayName(), TEXT)
                .append(Component.newline())
                .append(Component.text(entry.fileName(), MUTED))
                .append(entry.versionNumber() == null ? Component.empty()
                        : Component.newline().append(Component.text(entry.versionNumber(), MUTED)))
                .append(entry.removedBy() == null ? Component.empty()
                        : Component.newline().append(Component.text("removed by " + entry.removedBy(), MUTED)))
                .append(Component.newline())
                .append(Component.newline())
                .append(Component.text(entry.projectId() == null
                        ? "Not a Modrinth plugin. Restoring only puts the file back."
                        : "Restoring puts it back and tracks it again.", MUTED));

        String here = new Screen.TrashScreen().token();

        return line()
                .append(Component.text(INDENT))
                .append(Component.text(entry.displayName(), TEXT).hoverEvent(HoverEvent.showText(hover)))
                .append(entry.versionNumber() == null ? Component.empty()
                        : Component.text("  " + entry.versionNumber(), MUTED))
                .append(Component.text("  " + ago(entry.removedAt()), MUTED))
                .append(Component.space())
                .append(button("Restore", restoreCommand(entry, here, server), BRAND,
                        "Put " + entry.displayName() + " back"))
                .append(Component.space())
                .append(icon("×", DANGER, from(on("/catalog trash delete " + entry.storedAs(), server), here),
                        "Delete " + entry.displayName() + " permanently"))
                .build();
    }

    /**
     * @param server the server the trash belongs to, or null for this one
     */
    public static String restoreCommand(TrashEntry entry, String here, String server) {
        return from(on("/catalog trash restore " + entry.storedAs(), server), here);
    }

    /**
     * @param server the server the trash belongs to, or null for this one
     */
    public static List<Component> confirmEmpty(int count, String server) {

        List<Component> out = new ArrayList<>();

        out.add(line()
                .append(title("Empty the trash", DANGER))
                .append(where(server))
                .build());

        out.add(line()
                .append(Component.text(INDENT))
                .append(Component.text(count, TEXT))
                .append(Component.text(count == 1 ? " removal. This cannot be undone."
                        : " removals. This cannot be undone.", MUTED))
                .build());

        out.add(Component.empty());

        out.add(line()
                .append(Component.text(INDENT))
                .append(button("Confirm", confirming(on("/catalog trash delete all", server),
                                Press.on(new Screen.TrashScreen().token())),
                        DANGER, "Delete them now"))
                .append(Component.space())
                .append(button("Cancel", on("/catalog trash", server), MUTED, "Keep them"))
                .build());

        return out;
    }

}
