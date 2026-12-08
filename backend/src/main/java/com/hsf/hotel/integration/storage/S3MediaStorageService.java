package com.hsf.hotel.integration.storage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.net.URI;

/**
 * Cloudflare R2 / AWS S3 object storage client.
 * Activated when {@code app.storage.provider=s3} and credentials are provided.
 */
@Service
public class S3MediaStorageService {

    private static final Logger log = LoggerFactory.getLogger(S3MediaStorageService.class);

    private final boolean enabled;
    private final String bucket;
    private final String cdnBaseUrl;
    private final S3Client s3Client;

    public S3MediaStorageService(
            @Value("${app.storage.provider:local}") String provider,
            @Value("${app.storage.s3.endpoint:}") String endpoint,
            @Value("${app.storage.s3.bucket:}") String bucket,
            @Value("${app.storage.s3.region:auto}") String region,
            @Value("${app.storage.s3.access-key:}") String accessKey,
            @Value("${app.storage.s3.secret-key:}") String secretKey,
            @Value("${app.storage.cdn-base-url:}") String cdnBaseUrl) {
        this.bucket = bucket;
        this.cdnBaseUrl = cdnBaseUrl != null ? cdnBaseUrl.replaceAll("/+$", "") : "";
        boolean configured = "s3".equalsIgnoreCase(provider)
                && bucket != null && !bucket.isBlank()
                && accessKey != null && !accessKey.isBlank()
                && secretKey != null && !secretKey.isBlank();
        this.enabled = configured;
        if (configured) {
            S3ClientBuilder builder = S3Client.builder()
                    .region(Region.of(region == null || region.isBlank() ? "auto" : region))
                    .credentialsProvider(StaticCredentialsProvider.create(
                            AwsBasicCredentials.create(accessKey, secretKey)))
                    .serviceConfiguration(S3Configuration.builder()
                            .pathStyleAccessEnabled(true)
                            .build());
            if (endpoint != null && !endpoint.isBlank()) {
                builder.endpointOverride(URI.create(endpoint));
            }
            this.s3Client = builder.build();
            log.info("S3/R2 object storage enabled for bucket '{}'", bucket);
        } else {
            this.s3Client = null;
            log.info("S3/R2 object storage disabled (provider={}); using local disk storage.", provider);
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    public String upload(String key, byte[] content, String contentType) {
        if (!enabled || s3Client == null) {
            throw new IllegalStateException("S3/R2 storage is not enabled");
        }
        PutObjectRequest req = PutObjectRequest.builder()
                .bucket(bucket)
                .key(key)
                .contentType(contentType)
                .cacheControl("public, max-age=31536000, immutable")
                .build();
        s3Client.putObject(req, RequestBody.fromBytes(content));
        if (!cdnBaseUrl.isBlank()) {
            return cdnBaseUrl + "/" + key;
        }
        return key;
    }

    public void delete(String key) {
        if (!enabled || s3Client == null || key == null || key.isBlank()) {
            return;
        }
        String normalizedKey = (!cdnBaseUrl.isBlank() && key.startsWith(cdnBaseUrl + "/"))
                ? key.substring(cdnBaseUrl.length() + 1)
                : key;
        try {
            s3Client.deleteObject(DeleteObjectRequest.builder()
                    .bucket(bucket)
                    .key(normalizedKey)
                    .build());
        } catch (Exception e) {
            log.warn("Failed to delete S3 object {}: {}", normalizedKey, e.getMessage());
        }
    }
}
