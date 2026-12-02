package RIKU.server.infra.storage;

import java.io.IOException;
import java.net.URI;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;

@Slf4j
@Service
@RequiredArgsConstructor
public class S3Uploader {
    private final S3Client client;
    @Value("${cloud.aws.s3.bucket}") private String bucket;
    @Value("${storage.s3.base-prefix}") private String basePrefix;

    public String upload(MultipartFile file, String directory) throws IOException {
        var image = ValidatedImage.read(file, false);
        String key = basePrefix.replaceAll("/+$", "") + "/" + directory + "/" + UUID.randomUUID() + "." + image.format();
        String url = client.utilities().getUrl(b -> b.bucket(bucket).key(key)).toExternalForm();
        client.putObject(b -> b.bucket(bucket).key(key).contentType("image/" + image.format()),
                RequestBody.fromBytes(image.bytes()));
        registerCleanup(key, TransactionSynchronization.STATUS_ROLLED_BACK);
        return url;
    }

    public void deleteFileByUrl(String url) {
        if (url == null) return;
        URI stored;
        try { stored = URI.create(url); }
        catch (IllegalArgumentException invalidLegacyUrl) { return; }
        if (!"https".equalsIgnoreCase(stored.getScheme()) || stored.getHost() == null) return;
        var expected = client.utilities().getUrl(b -> b.bucket(bucket).key("key"));
        String pathPrefix = expected.getPath().substring(0, expected.getPath().length() - 3);
        if ((bucket + ".s3.amazonaws.com").equalsIgnoreCase(stored.getHost())) {
            pathPrefix = "/";
        } else if (!expected.getHost().equalsIgnoreCase(stored.getHost())) {
            return;
        }
        if (!stored.getPath().startsWith(pathPrefix)) return;
        String key = stored.getPath().substring(pathPrefix.length());
        if (key.startsWith(basePrefix.replaceAll("/+$", "") + "/")) registerCleanup(key, TransactionSynchronization.STATUS_COMMITTED);
    }

    private void registerCleanup(String key, int outcome) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCompletion(int status) {
                    if (status == outcome) delete(key);
                }
            });
        } else if (outcome == TransactionSynchronization.STATUS_COMMITTED) {
            delete(key);
        }
    }

    private void delete(String key) {
        try {
            client.deleteObject(b -> b.bucket(bucket).key(key));
        } catch (RuntimeException failure) {
            log.error("Failed to clean up S3 object {}", key, failure);
        }
    }
}
