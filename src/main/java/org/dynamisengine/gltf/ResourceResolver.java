package org.dynamisengine.gltf;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;

/** Opens one external buffer. The reader closes each returned stream. */
@FunctionalInterface
public interface ResourceResolver {
    InputStream open(String relativeUri) throws IOException;

    static ResourceResolver forAsset(Path asset) {
        return uri -> Files.newInputStream(resolve(asset, uri));
    }

    /** Resolves an external resource within the asset directory, including symlinks. */
    static Path resolve(Path asset, String uri) throws IOException {
        try {
            URI ref = URI.create(uri);
            if (ref.isAbsolute() || ref.getAuthority() != null || ref.getQuery() != null
                    || ref.getFragment() != null || Path.of(ref.getPath()).isAbsolute()) {
                throw new IOException("Expected relative buffer URI");
            }
            Path directory = asset.toAbsolutePath().getParent().toRealPath();
            Path file = directory.resolve(ref.getPath()).toRealPath();
            if (!file.startsWith(directory)) throw new IOException("External buffer outside asset directory");
            return file;
        } catch (IllegalArgumentException ex) {
            throw new IOException("Invalid external buffer URI", ex);
        }
    }
}
