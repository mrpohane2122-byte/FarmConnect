package com.farmconnect.images;

public interface ImageStorage {
    StoredImage upload(byte[] bytes, String folder, int width, int height);

    void delete(String publicId);

    record StoredImage(String publicId, String secureUrl) {
    }
}
