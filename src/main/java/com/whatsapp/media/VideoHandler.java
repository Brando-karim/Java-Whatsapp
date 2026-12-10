package com.whatsapp.media;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.function.Consumer;

/**
 * Capture video : images reduites (320 px de large) encodees en JPEG, ~10 images/s.
 *
 * Le JDK n'a pas d'API camera. Ordre des sources :
 *  1. Webcam, si la bibliotheque optionnelle "webcam-capture" (sarxos) est dans le pom.xml
 *     (utilisee par reflexion : le projet compile sans elle).
 *  2. Sinon, capture de l'ecran (java.awt.Robot) : aucune dependance, ideal pour la demo.
 */
public class VideoHandler {
    public static final int WIDTH = 320;
    public static final int FPS = 10;

    /** Source d'images. */
    public interface FrameSource {
        BufferedImage grab() throws Exception;
        void close();
        String name();
    }

    private volatile boolean running;
    private volatile boolean enabled = true;
    private Thread thread;
    private FrameSource source;

    public void start(Consumer<byte[]> onFrame) throws Exception {
        source = openSource();
        System.out.println("[VideoHandler] Source video : " + source.name());
        running = true;
        final FrameSource src = source;
        thread = new Thread(() -> {
            long delay = 1000L / FPS;
            boolean errorShown = false;
            while (running) {
                long t0 = System.currentTimeMillis();
                try {
                    if (enabled) {
                        BufferedImage img = src.grab();
                        if (img != null) {
                            onFrame.accept(encode(scale(img)));
                        }
                    }
                } catch (Exception e) {
                    if (!errorShown) {
                        System.err.println("[VideoHandler] Erreur de capture : " + e);
                        errorShown = true;
                    }
                }
                long sleep = delay - (System.currentTimeMillis() - t0);
                if (sleep > 0) {
                    try {
                        Thread.sleep(sleep);
                    } catch (InterruptedException e) {
                        break;
                    }
                }
            }
            src.close();
        }, "video-capture");
        thread.setDaemon(true);
        thread.start();
    }

    public void stop() {
        running = false;
        if (thread != null) {
            thread.interrupt();
            thread = null;
        }
    }

    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public boolean isEnabled() { return enabled; }

    // ---------- Sources ----------

    private FrameSource openSource() throws Exception {
        FrameSource cam = tryOpenWebcam();
        return cam != null ? cam : new ScreenSource();
    }

    private FrameSource tryOpenWebcam() {
        try {
            final Class<?> webcamClass = Class.forName("com.github.sarxos.webcam.Webcam");
            final Object cam = webcamClass.getMethod("getDefault").invoke(null);
            if (cam == null) {
                return null;
            }
            try {
                webcamClass.getMethod("setViewSize", Dimension.class).invoke(cam, new Dimension(320, 240));
            } catch (Exception ignored) {
                // taille non supportee : on garde celle par defaut
            }
            webcamClass.getMethod("open").invoke(cam);
            return new FrameSource() {
                public BufferedImage grab() throws Exception {
                    return (BufferedImage) webcamClass.getMethod("getImage").invoke(cam);
                }
                public void close() {
                    try {
                        webcamClass.getMethod("close").invoke(cam);
                    } catch (Exception ignored) {
                        // rien a faire
                    }
                }
                public String name() { return "Webcam"; }
            };
        } catch (Throwable notAvailable) {
            return null;
        }
    }

    private static class ScreenSource implements FrameSource {
        private final Robot robot;
        private final Rectangle area;

        ScreenSource() throws Exception {
            robot = new Robot();
            Dimension size = Toolkit.getDefaultToolkit().getScreenSize();
            area = new Rectangle(size);
        }

        public BufferedImage grab() { return robot.createScreenCapture(area); }
        public void close() { }
        public String name() { return "Capture d'ecran (aucune webcam)"; }
    }

    // ---------- Encodage ----------

    static BufferedImage scale(BufferedImage src) {
        int w = WIDTH;
        int h = Math.max(1, src.getHeight() * w / src.getWidth());
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    public static byte[] encode(BufferedImage img) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ImageWriteParam param = writer.getDefaultWriteParam();
        param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        param.setCompressionQuality(0.6f);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(bos)) {
            writer.setOutput(ios);
            writer.write(null, new IIOImage(img, null, null), param);
        } finally {
            writer.dispose();
        }
        return bos.toByteArray();
    }
}
