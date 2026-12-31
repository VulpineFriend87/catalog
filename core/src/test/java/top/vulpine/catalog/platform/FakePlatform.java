package top.vulpine.catalog.platform;

import top.vulpine.catalog.update.model.ServerPlatform;
import top.vulpine.catalog.update.model.ServerTarget;

import java.nio.file.Path;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A server whose files are in one folder. Tasks run at once.
 */
public final class FakePlatform implements Platform {

    private final Path directory;

    /** The file names of the enabled plugins. */
    public final Set<String> enabled = new HashSet<>();

    public ServerPlatform type = ServerPlatform.PAPER;

    public FakePlatform(Path directory) {
        this.directory = directory;
    }

    @Override
    public Path pluginsFolder() {
        return directory;
    }

    @Override
    public ServerTarget target() {
        return ServerTarget.builder().platform(type).gameVersion("1.21.4").javaVersion(21).build();
    }

    @Override
    public String ownFileName() {
        return "Catalog.jar";
    }

    @Override
    public String stagingName() {
        return "update";
    }

    @Override
    public void applyAtRestart(Path from, String fileName) {
    }

    @Override
    public boolean isStaged(String fileName) {
        return false;
    }

    @Override
    public boolean cancelStaged(String fileName) {
        return true;
    }

    @Override
    public boolean isEnabled(Path jar) {
        return enabled.contains(jar.getFileName().toString());
    }

    @Override
    public String notEnabled(String name) {
        return null;
    }

    @Override
    public boolean reload() {
        return true;
    }

    @Override
    public List<String> authors() {
        return List.of();
    }

    @Override
    public Path dataFolder() {
        return directory;
    }

    @Override
    public Path ownJar() {
        return directory.resolve(ownFileName());
    }

    @Override
    public String version() {
        return "test";
    }

    @Override
    public void async(Runnable task) {
        task.run();
    }

    @Override
    public String serverVersion() {
        return "test";
    }

    @Override
    public void later(Runnable task, Duration delay) {
        task.run();
    }

    @Override
    public void repeat(Runnable task, Duration period) {
    }

}
