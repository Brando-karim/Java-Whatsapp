package com.whatsapp.ui.profile;

import com.whatsapp.model.UserProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

class ProfilePhotoTest {
    @Test
    void acceptsJpegAndPngAndCropsTheMiddle(@TempDir Path dir) throws Exception {
        BufferedImage image = new BufferedImage(480, 160, BufferedImage.TYPE_INT_RGB);
        for (int x = 160; x < 320; x++) {
            for (int y = 0; y < 160; y++) image.setRGB(x, y, 0xFF0000);
        }
        for (String format : new String[]{"jpeg", "png"}) {
            var file = dir.resolve("test." + format).toFile();
            assertTrue(ImageIO.write(image, format, file));
            String photo = ProfilePhoto.prepare(file);
            assertTrue(UserProfile.validPhoto(photo));
            byte[] rgb = Base64.getDecoder().decode(photo.substring(UserProfile.PREFIX.length()));
            // Compare the decoded source, including JPEG color bleed at both edges.
            BufferedImage source = ImageIO.read(file);
            for (int x = 0; x < UserProfile.SIZE; x++) {
                int pixel = source.getRGB(160 + x, 0);
                assertEquals((pixel >> 16) & 255, Byte.toUnsignedInt(rgb[x * 3]));
                assertEquals((pixel >> 8) & 255, Byte.toUnsignedInt(rgb[x * 3 + 1]));
                assertEquals(pixel & 255, Byte.toUnsignedInt(rgb[x * 3 + 2]));
            }
        }
    }

    @Test
    void rejectsInvalidAndOversizedInput(@TempDir Path dir) throws Exception {
        var bad = Files.writeString(dir.resolve("unknown.png"), "invalid");
        assertThrows(IOException.class, () -> ProfilePhoto.prepare(bad.toFile()));
        try (var oversized = new java.io.RandomAccessFile(bad.toFile(), "rw")) {
            oversized.setLength(10 * 1024 * 1024 + 1);
        }
        assertThrows(IOException.class, () -> ProfilePhoto.prepare(bad.toFile()));
    }
}
