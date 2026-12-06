package com.grabpic.backend.service;

import java.time.Duration;
import java.util.Optional;

public interface StorageService {

    record StorageObjectInfo(long size, String contentType) {
    }

    /**
     * Uploads raw bytes to the storage provider under the specified object key.
     *
     * @param objectKey   the destination path / key within the bucket or base directory
     * @param bytes       the binary payload to store
     * @param contentType MIME content type (e.g. "image/jpeg", "image/png")
     * @return the persisted objectKey
     */
    String upload(String objectKey, byte[] bytes, String contentType);

    /**
     * Downloads all bytes for the given object key from storage.
     *
     * @param objectKey the object key to retrieve
     * @return the binary payload
     */
    byte[] download(String objectKey);

    /**
     * Generates a temporary signed GET URL for client access to a private object.
     * For local storage, returns a local URL endpoint.
     *
     * @param objectKey the object key
     * @param duration  the validity period
     * @return time-limited signed URL string
     */
    String generateSignedUrl(String objectKey, Duration duration);

    /**
     * Generates a temporary V4 signed PUT URL allowing a client to upload an object
     * directly to cloud storage with the specified Content-Type.
     *
     * @param objectKey   the destination object key
     * @param contentType MIME content type bound into the signature
     * @param duration    the validity period
     * @return time-limited signed PUT URL string
     */
    String generateSignedUploadUrl(String objectKey, String contentType, Duration duration);

    /**
     * Retrieves object metadata (size and contentType) if the object exists in storage.
     *
     * @param objectKey the object key to inspect
     * @return Optional containing metadata if present, or empty if not found
     */
    Optional<StorageObjectInfo> getObjectInfo(String objectKey);

    /**
     * Deletes a single object from storage.
     *
     * @param objectKey the object key to remove
     */
    void delete(String objectKey);

    /**
     * Deletes all objects sharing the specified prefix (e.g. all photos under an event).
     *
     * @param prefix the key prefix (e.g. "events/123/")
     */
    void deletePrefix(String prefix);

    /**
     * Checks if an object exists in storage.
     *
     * @param objectKey the object key to check
     * @return true if object exists, false otherwise
     */
    boolean exists(String objectKey);
}
