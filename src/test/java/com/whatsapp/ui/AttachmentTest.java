package com.whatsapp.ui;

import com.whatsapp.protocol.Attachment;
import com.whatsapp.ui.chat.AttachmentView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

class AttachmentTest {
    @Test
    void imagePreviewFitsChatAndOriginalBytesArePreserved(@TempDir Path dir) throws Exception {
        var image = new BufferedImage(640, 480, BufferedImage.TYPE_INT_RGB);
        var random = new java.util.Random(2);
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) image.setRGB(x, y, random.nextInt());
        }
        for (String type : new String[]{"png", "jpeg"}) {
            Path path = dir.resolve("photo été." + type);
            ImageIO.write(image, type, path.toFile());
            var upload = AttachmentView.prepare(path);
            assertArrayEquals(Files.readAllBytes(path), upload.bytes());
            assertFalse(upload.file().preview().isEmpty());
            assertTrue(upload.file().descriptor().length() <= 4096);
            assertEquals(upload.file(), Attachment.parse(upload.file().descriptor()));
        }
    }

    @Test
    void savingReplacesOnlyTheChosenFileAndPreservesBytes(@TempDir Path dir) throws Exception {
        Path target = Files.writeString(dir.resolve("selected.pdf"), "old");
        Path other = Files.writeString(dir.resolve("other.pdf"), "original");
        byte[] data = new byte[Attachment.CHUNK + 1];
        new java.util.Random(8).nextBytes(data);
        AttachmentView.save(target, data);
        assertArrayEquals(data, Files.readAllBytes(target));
        assertEquals("original", Files.readString(other));
        try (var files = Files.list(dir)) {
            assertEquals(2, files.count());
        }
    }

    @Test
    void binaryAndEmptyFilesDoNotNeedThumbnails(@TempDir Path dir) throws Exception {
        var path = Files.createFile(dir.resolve("document.png"));
        assertEquals(0, AttachmentView.prepare(path).file().size());
        Files.writeString(path, "not an image");
        assertTrue(AttachmentView.prepare(path).file().preview().isEmpty());
    }

    @Test
    void unsafeNamesAndInvalidSizesAreRejected() {
        for (var name : new String[]{"", "../a.txt", "a\\b", "x:y", "NUL.txt", "a\nb", "bad."}) {
            assertThrows(IllegalArgumentException.class, () -> new Attachment(name, 1, ""));
        }
        assertNull(Attachment.parse(Attachment.PREFIX + "2:bad!:"));
        assertThrows(IllegalArgumentException.class, () -> new Attachment("x", -1, ""));
        assertThrows(IllegalArgumentException.class, () -> new Attachment("x", Attachment.MAX_BYTES + 1, ""));
        var bytes = new ByteArrayOutputStream();
        String chunk = Base64.getEncoder().encodeToString(new byte[3]);
        Attachment.append(bytes, chunk, 4);
        assertThrows(IllegalArgumentException.class, () -> Attachment.append(bytes, chunk, 4));
        assertEquals(3, bytes.size());
    }
}
