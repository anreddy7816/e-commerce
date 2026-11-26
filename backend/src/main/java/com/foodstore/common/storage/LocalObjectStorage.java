package com.foodstore.common.storage;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.regex.Pattern;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Stores files under {@code app.storage.local-dir} and serves them read-only at {@code /media/**}. */
@Component
@ConditionalOnProperty(prefix = "app.storage", name = "provider", havingValue = "local", matchIfMissing = true)
public class LocalObjectStorage implements ObjectStorage {

    private static final Pattern SAFE_KEY = Pattern.compile("^[a-z0-9][a-z0-9/_.-]{0,200}$");

    private final Path root;
    private final StorageProperties props;

    public LocalObjectStorage(StorageProperties props) {
        this.props = props;
        this.root = Path.of(props.localDir()).toAbsolutePath().normalize();
        try {
            Files.createDirectories(root);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create storage directory " + root, e);
        }
    }

    @Override
    public void put(String key, byte[] content, String contentType) {
        Path target = resolve(key);
        try {
            Files.createDirectories(target.getParent());
            Path tmp = Files.createTempFile(target.getParent(), ".upload", ".tmp");
            Files.write(tmp, content);
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to store " + key, e);
        }
    }

    @Override
    public void delete(String key) {
        try {
            Files.deleteIfExists(resolve(key));
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to delete " + key, e);
        }
    }

    @Override
    public String publicUrl(String key) {
        return key == null ? null : props.publicBaseUrl() + "/" + key;
    }

    Path root() {
        return root;
    }

    private Path resolve(String key) {
        if (key == null || !SAFE_KEY.matcher(key).matches() || key.contains("..")) {
            throw new IllegalArgumentException("Unsafe storage key");
        }
        Path p = root.resolve(key).normalize();
        if (!p.startsWith(root)) {
            throw new IllegalArgumentException("Unsafe storage key");
        }
        return p;
    }

    /** Serves stored files at /media/** (local provider only). Long cache: keys are immutable. */
    @Configuration
    @ConditionalOnProperty(prefix = "app.storage", name = "provider", havingValue = "local", matchIfMissing = true)
    static class MediaResources implements WebMvcConfigurer {

        private final LocalObjectStorage storage;

        MediaResources(LocalObjectStorage storage) {
            this.storage = storage;
        }

        @Override
        public void addResourceHandlers(ResourceHandlerRegistry registry) {
            registry.addResourceHandler("/media/**")
                    .addResourceLocations(storage.root().toUri().toString())
                    .setCacheControl(org.springframework.http.CacheControl.maxAge(java.time.Duration.ofDays(365))
                            .cachePublic().immutable());
        }
    }
}
