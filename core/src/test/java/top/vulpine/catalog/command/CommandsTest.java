package top.vulpine.catalog.command;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import revxrsal.commands.Lamp;
import revxrsal.commands.command.CommandActor;
import top.vulpine.catalog.Catalog;
import top.vulpine.catalog.command.argument.Callers;
import top.vulpine.catalog.command.navigation.ClickCommand;
import top.vulpine.catalog.config.Config;
import top.vulpine.catalog.platform.FakePlatform;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

@DisplayName("Commands")
class CommandsTest {

    /**
     * Lamp checks the shape of every command at registration. Optional parameters, flags and
     * parameters with spaces must come last. A wrong shape keeps the plugin from loading.
     */
    @Test
    @DisplayName("every command has a shape Lamp will accept")
    void registers() {

        Lamp<CommandActor> lamp = Lamp.<CommandActor>builder()
                .permissionFactory((annotations, l) -> actor -> true)
                .accept(new Callers<>(actor -> null))
                .build();

        // Never started: registration only reflects over the classes.
        Catalog catalog = new Catalog(new FakePlatform(Path.of("")), Config::new);

        assertDoesNotThrow(() -> {
            lamp.register(new Commands(catalog, null).registries().toArray());
            lamp.register(new ClickCommand(null));
        });
    }

}
