package com.farmconnect.images;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ImageValidatorTest {
    private final ImageValidator validator = new ImageValidator();

    @Test
    void acceptsAValidPngImage() throws Exception {
        BufferedImage image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        MockMultipartFile file = new MockMultipartFile(
                "file", "farm.png", "image/png", output.toByteArray());

        assertArrayEquals(output.toByteArray(), validator.validate(file));
    }

    @Test
    void rejectsAFileWithAnUnsupportedFormat() {
        MockMultipartFile file = new MockMultipartFile(
                "file", "farm.txt", "text/plain", "not an image".getBytes());

        assertThrows(IllegalArgumentException.class, () -> validator.validate(file));
    }

    @Test
    void rejectsAnOversizedFile() {
        byte[] bytes = new byte[(int) ImageValidator.MAX_BYTES + 1];
        MockMultipartFile file = new MockMultipartFile(
                "file", "farm.png", "image/png", bytes);

        assertThrows(IllegalArgumentException.class, () -> validator.validate(file));
    }

    @Test
    void rejectsAnImageWithOversizedDimensions() throws Exception {
        BufferedImage image = new BufferedImage(
                ImageValidator.MAX_WIDTH + 1, 100, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        MockMultipartFile file = new MockMultipartFile(
                "file", "wide.png", "image/png", output.toByteArray());

        assertThrows(IllegalArgumentException.class, () -> validator.validate(file));
    }

    @Test
    void rejectsAnInconsistentImageMediaType() {
        MockMultipartFile file = new MockMultipartFile(
                "file", "farm.png", "application/octet-stream", new byte[]{1, 2, 3});

        assertThrows(IllegalArgumentException.class, () -> validator.validate(file));
    }
}
