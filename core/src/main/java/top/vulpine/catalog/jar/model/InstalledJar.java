package top.vulpine.catalog.jar.model;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.experimental.Accessors;

import java.nio.file.Path;

/**
 * One hashed and inspected jar in the plugins folder.
 */
@Getter
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Accessors(fluent = true)
public final class InstalledJar {

    private final String fileName;
    private final long size;
    private final long lastModified;
    private final String sha512;
    private final PluginDescriptor info;

    /** Its Modrinth project, or null when it was not identified. */
    private final String projectId;

    public InstalledJar(Path path, long size, long lastModified, String sha512, PluginDescriptor info) {
        this(path.getFileName().toString(), size, lastModified, sha512, info, null);
    }

    /**
     * @param projectId the Modrinth project its hash belongs to, or null for none
     * @return this jar as a build of that project
     */
    public InstalledJar identified(String projectId) {
        return new InstalledJar(fileName, size, lastModified, sha512, info, projectId);
    }

    /**
     * Whether this jar is unchanged since it was last scanned.
     *
     * <p>Size and modification time together are enough to skip re-hashing.</p>
     *
     * @param size         the size recorded previously
     * @param lastModified the modification time recorded previously
     * @return true if the file looks untouched
     */
    public boolean matches(long size, long lastModified) {
        return this.size == size && this.lastModified == lastModified;
    }

    @Override
    public String toString() {
        return "InstalledJar(" + fileName + ", " + (info.isPlugin() ? info.pluginName() : "no descriptor") + ")";
    }

}
