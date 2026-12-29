package com.farmconnect.images;

import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;

@Component
public class ImageValidator {
    public static final long MAX_BYTES = 5L * 1024 * 1024;
    public static final int MAX_WIDTH = 4096;
    public static final int MAX_HEIGHT = 4096;
    public static final int MAX_PIXELS = 16_777_216;
    private static final Set<String> ALLOWED_FORMATS = Set.of("JPEG", "PNG", "WEBP");

    public byte[] validate(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Select an image to upload");
        }
        if (file.getSize() > MAX_BYTES) {
            throw new IllegalArgumentException("Image must be 5 MB or smaller");
        }
        try {
            byte[] bytes = file.getBytes();
            if (bytes.length > MAX_BYTES) {
                throw new IllegalArgumentException("Image must be 5 MB or smaller");
            }
            String contentType = file.getContentType();
            if (contentType != null
                    && !Set.of("image/jpeg", "image/png", "image/webp").contains(contentType.toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException("Only JPEG, PNG, and WebP images are supported");
            }
            try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
                if (input == null) {
                    throw new IllegalArgumentException("The selected file is not a valid image");
                }
                Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
                if (!readers.hasNext()) {
                    throw new IllegalArgumentException("Only JPEG, PNG, and WebP images are supported");
                }
                ImageReader reader = readers.next();
                try {
                    reader.setInput(input, true, true);
                    String format = reader.getFormatName().toUpperCase(Locale.ROOT);
                    if (!ALLOWED_FORMATS.contains(format)) {
                        throw new IllegalArgumentException("Only JPEG, PNG, and WebP images are supported");
                    }
                    int width = reader.getWidth(0);
                    int height = reader.getHeight(0);
                    if (width <= 0 || height <= 0
                            || width > MAX_WIDTH
                            || height > MAX_HEIGHT
                            || (long) width * (long) height > MAX_PIXELS) {
                        throw new IllegalArgumentException("Image dimensions exceed the allowed size");
                    }
                    reader.read(0);
                } finally {
                    reader.dispose();
                }
            }
            return bytes;
        } catch (IOException | RuntimeException exception) {
            if (exception instanceof IllegalArgumentException) {
                throw (IllegalArgumentException) exception;
            }
            throw new IllegalArgumentException("The selected image is corrupted or unsupported", exception);
        }
    }
}
