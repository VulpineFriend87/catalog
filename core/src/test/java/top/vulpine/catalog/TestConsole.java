package top.vulpine.catalog;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.jetbrains.annotations.NotNull;
import revxrsal.commands.Lamp;
import revxrsal.commands.command.CommandActor;
import top.vulpine.catalog.command.Commands;
import top.vulpine.catalog.command.argument.Callers;
import top.vulpine.catalog.command.navigation.ClickContext;
import top.vulpine.catalog.platform.Viewer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A console that runs one server's commands and keeps what it is sent.
 */
final class TestConsole implements CommandActor, Viewer {

    final List<String> lines = new ArrayList<>();

    /** The commands behind the buttons it was sent. */
    final List<String> clicks = new ArrayList<>();

    /** Players get buttons. The console gets their commands as text. */
    boolean player;

    /** The permissions it holds. */
    List<String> nodes = List.of("command", "on");

    private final Lamp<CommandActor> lamp;

    private final ClickContext context = new ClickContext();

    TestConsole(Catalog catalog) {

        lamp = Lamp.<CommandActor>builder()
                .accept(new Callers<>(actor -> this))
                .dependency(Catalog.class, catalog)
                .build();

        lamp.register(new Commands(catalog, context).registries().toArray());
        context.dispatcher((actor, line) -> lamp.dispatch(actor, line));
    }

    /**
     * @return what the line sent
     */
    String run(String line) {
        lines.clear();
        clicks.clear();
        lamp.dispatch(this, line);
        return String.join("\n", lines);
    }

    /**
     * Presses the button that runs {@code command} on the last screen.
     *
     * @return what it sent
     */
    String press(String command) {

        String click = clicks.stream().filter(one -> ClickContext.strip(one).equals(command)).findFirst()
                .orElseThrow(() -> new AssertionError(command + " is not in " + clicks));

        if (!click.startsWith(ClickContext.CLICK)) {
            return run(click.substring(1));
        }

        lines.clear();
        clicks.clear();
        context.press(this, click.substring(ClickContext.CLICK.length()));
        return String.join("\n", lines);
    }

    @Override
    public @NotNull String name() {
        return "CONSOLE";
    }

    @Override
    public @NotNull UUID uniqueId() {
        return new UUID(0, 0);
    }

    @Override
    public void sendRawMessage(@NotNull String message) {
        lines.add(message);
    }

    @Override
    public void sendRawError(@NotNull String message) {
        lines.add(message);
    }

    @Override
    public Lamp<CommandActor> lamp() {
        return lamp;
    }

    @Override
    public boolean isPlayer() {
        return player;
    }

    @Override
    public void send(Component line) {
        lines.add(PlainTextComponentSerializer.plainText().serialize(line));
        collect(line);
    }

    private void collect(Component component) {

        if (component.clickEvent() != null) {
            clicks.add(component.clickEvent().value());
        }

        component.children().forEach(this::collect);
    }

    @Override
    public boolean has(String node) {
        return nodes.stream().anyMatch(held -> node.equals(held) || node.startsWith(held + "."));
    }

    @Override
    public boolean hasAny(String node) {
        return has(node) || nodes.stream().anyMatch(held -> held.startsWith(node + "."));
    }

}
