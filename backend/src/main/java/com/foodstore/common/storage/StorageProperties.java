package com.foodstore.common.storage;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param provider      {@code local} (default) — later {@code s3}
 * @param localDir      directory for the local provider
 * @param publicBaseUrl prefix for public object URLs, e.g. {@code /media} or {@code https://cdn.example.in}
 */
@ConfigurationProperties(prefix = "app.storage")
public record StorageProperties(String provider, String localDir, String publicBaseUrl) {

    public StorageProperties {
        provider = provider == null ? "local" : provider;
        localDir = localDir == null ? "./storage" : localDir;
        publicBaseUrl = publicBaseUrl == null ? "/media" : publicBaseUrl.replaceAll("/+$", "");
    }
}
