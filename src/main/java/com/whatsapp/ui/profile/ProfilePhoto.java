package com.whatsapp.ui.profile;

import com.whatsapp.model.UserProfile;
import javafx.scene.control.Label;
import javafx.scene.image.ImageView;
import javafx.scene.image.Image;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.shape.Circle;

import javax.imageio.ImageIO;
import javax.imageio.stream.FileImageInputStream;
import java.awt.Color;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.Base64;

import static com.whatsapp.model.UserProfile.SIZE;

public final class ProfilePhoto {
    private ProfilePhoto() {}

    /** Decode locally, crop to the center and strip metadata before sending any pixels. */
    public static String prepare(File file) throws IOException {
        if (file.length() > 10 * 1024 * 1024) throw new IOException("File too large");
        try (var stream = new FileImageInputStream(file)) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw new IOException("Unknown format");
            var reader = readers.next();
            try {
                String format = reader.getFormatName();
                if (!"JPEG".equalsIgnoreCase(format) && !"PNG".equalsIgnoreCase(format)) {
                    throw new IOException("Unsupported image");
                }
                reader.setInput(stream, true, true);
                int w = reader.getWidth(0), h = reader.getHeight(0);
                if (w < 1 || h < 1 || (long) w * h > 40_000_000) throw new IOException("Invalid dimensions");
                int side = Math.min(w, h);
                var params = reader.getDefaultReadParam();
                params.setSourceRegion(new Rectangle((w - side) / 2, (h - side) / 2, side, side));
                int step = Math.max(1, side / (2 * SIZE));
                params.setSourceSubsampling(step, step, 0, 0);
                var thumb = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB);
                var graphics = thumb.createGraphics();
                try {
                    graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                            RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                    graphics.drawImage(reader.read(0, params), 0, 0, SIZE, SIZE, Color.WHITE, null);
                } finally {
                    graphics.dispose();
                }
                byte[] pixels = new byte[SIZE * SIZE * 3];
                int offset = 0;
                for (int rgb : thumb.getRGB(0, 0, SIZE, SIZE, null, 0, SIZE)) {
                    pixels[offset++] = (byte) (rgb >> 16);
                    pixels[offset++] = (byte) (rgb >> 8);
                    pixels[offset++] = (byte) rgb;
                }
                return UserProfile.PREFIX + Base64.getEncoder().encodeToString(pixels);
            } finally {
                reader.dispose();
            }
        }
    }

    static void display(Label avatar, String name, String photo, int diameter) {
        if (photo == null) {
            avatar.setGraphic(null);
            avatar.setText(name.substring(0, name.offsetByCodePoints(0, 1)).toUpperCase());
            return;
        }
        avatar.setText("");
        avatar.setGraphic(round(image(photo), diameter));
    }

    static Image image(String photo) {
        byte[] pixels = Base64.getDecoder().decode(photo.substring(UserProfile.PREFIX.length()));
        var image = new WritableImage(SIZE, SIZE);
        image.getPixelWriter().setPixels(0, 0, SIZE, SIZE, PixelFormat.getByteRgbInstance(),
                pixels, 0, SIZE * 3);
        return image;
    }

    static ImageView round(Image image, int diameter) {
        ImageView view = new ImageView(image);
        view.setFitWidth(diameter);
        view.setFitHeight(diameter);
        double radius = diameter / 2.0;
        view.setClip(new Circle(radius, radius, radius));
        return view;
    }
}
