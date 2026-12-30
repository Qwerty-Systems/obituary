package com.qwerty.legacy.storage;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.io.AbstractResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;

@Configuration
public class StorageConfig {

    @Bean
    @ConditionalOnProperty(name = "app.storage.type", havingValue = "local", matchIfMissing = true)
    Storage localStorage(Environment env) {
        Path root = Path.of(env.getRequiredProperty("app.storage.dir")).toAbsolutePath().normalize();
        return new Storage() {
            private Path path(String key) {
                Path p = root.resolve(key).normalize();
                if (!p.startsWith(root)) {
                    throw new IllegalArgumentException("Bad storage key");
                }
                return p;
            }

            public void put(String key, byte[] data, String contentType) {
                try {
                    Files.createDirectories(path(key).getParent());
                    Files.write(path(key), data);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }

            public void put(String key, Path file, String contentType) {
                try {
                    Files.createDirectories(path(key).getParent());
                    Files.copy(file, path(key), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }

            public Resource load(String key) {
                return new FileSystemResource(path(key));
            }

            public void delete(String key) {
                try {
                    Files.deleteIfExists(path(key));
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
        };
    }

    /** Any S3-compatible store: SeaweedFS, AWS S3, R2 and so on. */
    @Bean
    @ConditionalOnProperty(name = "app.storage.type", havingValue = "s3")
    Storage s3Storage(Environment env) {
        String bucket = env.getRequiredProperty("app.storage.bucket");
        String endpoint = env.getProperty("app.storage.endpoint", "");
        var builder = S3Client.builder()
                .region(Region.of(env.getRequiredProperty("app.storage.region")))
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(
                        env.getRequiredProperty("app.storage.access-key"),
                        env.getRequiredProperty("app.storage.secret-key"))))
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED);
        if (!endpoint.isBlank()) {
            builder.endpointOverride(URI.create(endpoint)).forcePathStyle(true);
        }
        S3Client s3 = builder.build();
        return new Storage() {
            private volatile boolean bucketReady;

            private void ensureBucket() {
                if (bucketReady) {
                    return;
                }
                try {
                    s3.headBucket(b -> b.bucket(bucket));
                } catch (NoSuchBucketException e) {
                    s3.createBucket(b -> b.bucket(bucket));
                }
                bucketReady = true;
            }

            public void put(String key, byte[] data, String contentType) {
                ensureBucket();
                s3.putObject(b -> b.bucket(bucket).key(key).contentType(contentType), RequestBody.fromBytes(data));
            }

            public void put(String key, Path file, String contentType) {
                ensureBucket();
                s3.putObject(b -> b.bucket(bucket).key(key).contentType(contentType), RequestBody.fromFile(file));
            }

            public Resource load(String key) {
                return new AbstractResource() {
                    public String getDescription() {
                        return "s3:" + key;
                    }

                    @Override
                    public long contentLength() {
                        return s3.headObject(b -> b.bucket(bucket).key(key)).contentLength();
                    }

                    @Override
                    public boolean exists() {
                        return true;
                    }

                    public InputStream getInputStream() {
                        return s3.getObject(b -> b.bucket(bucket).key(key));
                    }
                };
            }

            public void delete(String key) {
                s3.deleteObject(b -> b.bucket(bucket).key(key));
            }
        };
    }
}
