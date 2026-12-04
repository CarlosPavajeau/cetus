package com.cantte.cetus.aws;

import java.net.URI;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.kms.KmsClient;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * Seals with the JVM's {@link SecretCipher} what the native worker opens, as the API does in production, and reads
 * back what the worker stored: the sealed format must not depend on how the worker was compiled.
 */
public final class LocalStackSecrets implements AutoCloseable {

    private static final String BUCKET = "cetus-documents";

    private final KmsClient kms;
    private final S3Client s3;
    private final SecretCipher cipher = new SecretCipher();

    public LocalStackSecrets(String endpoint) {
        var credentials = StaticCredentialsProvider.create(AwsBasicCredentials.create("test", "test"));
        kms = KmsClient.builder()
                .region(Region.US_EAST_1)
                .credentialsProvider(credentials)
                .endpointOverride(URI.create(endpoint))
                .httpClientBuilder(UrlConnectionHttpClient.builder())
                .build();
        s3 = S3Client.builder()
                .region(Region.US_EAST_1)
                .credentialsProvider(credentials)
                .endpointOverride(URI.create(endpoint))
                .forcePathStyle(true)
                .httpClientBuilder(UrlConnectionHttpClient.builder())
                .build();
        cipher.kms = kms;
        cipher.keyId = "alias/cetus";
    }

    public byte[] sealText(String value) {
        return cipher.sealText(value);
    }

    public void putSealed(String key, byte[] plaintext) {
        s3.putObject(r -> r.bucket(BUCKET).key(key), RequestBody.fromBytes(cipher.seal(plaintext)));
    }

    public byte[] getObject(String key) {
        return s3.getObjectAsBytes(r -> r.bucket(BUCKET).key(key)).asByteArray();
    }

    @Override
    public void close() {
        kms.close();
        s3.close();
    }
}
