package com.example.uberprojectentityservice;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;

import java.net.URI;
import java.time.Duration;

/** Works with every S3-compatible storage. The bucket is private, so files only go through this service. */
@Component
class S3DocumentStore implements DocumentStore {

    @ConfigurationProperties("storage")
    record Settings(URI url, String bucket, String accessKey, String secretKey) {
    }

    private final S3Client s3;
    private final String bucket;

    S3DocumentStore(Settings settings) {
        this.bucket = settings.bucket();
        this.s3 = S3Client.builder()
                .endpointOverride(settings.url())
                .region(Region.US_EAST_1) // the client needs one, the local storage ignores it
                .forcePathStyle(true)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(settings.accessKey(), settings.secretKey())))
                .httpClient(UrlConnectionHttpClient.create())
                .overrideConfiguration(o -> o.apiCallTimeout(Duration.ofSeconds(20)))
                .build();
    }

    @Override
    public void put(String key, String contentType, byte[] content) {
        try {
            upload(key, contentType, content);
        } catch (NoSuchBucketException ex) {
            s3.createBucket(b -> b.bucket(bucket)); // the first file ever
            upload(key, contentType, content);
        }
    }

    private void upload(String key, String contentType, byte[] content) {
        s3.putObject(b -> b.bucket(bucket).key(key).contentType(contentType), RequestBody.fromBytes(content));
    }

    @Override
    public byte[] get(String key) {
        return s3.getObjectAsBytes(b -> b.bucket(bucket).key(key)).asByteArray();
    }

    @Override
    public void delete(String key) {
        s3.deleteObject(b -> b.bucket(bucket).key(key));
    }
}
