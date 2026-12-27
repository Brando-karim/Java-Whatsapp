package com.whatsapp.ui.chat;

import com.whatsapp.protocol.Attachment;
import com.whatsapp.ui.core.ChatBackend;
import com.whatsapp.ui.util.Styles;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Base64;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/** Prepare images locally. Always send and save the original bytes. */
public final class AttachmentView {
    private AttachmentView() {}

    public record Upload(Attachment file, byte[] bytes) {}

    public static Upload prepare(Path path) throws IOException {
        if (!Files.isRegularFile(path) || Files.size(path) > Attachment.MAX_BYTES) {
            throw new IOException("Fichier non valide ou supérieur à 10 Mo.");
        }
        byte[] data;
        try (var input = Files.newInputStream(path)) {
            data = input.readNBytes(Attachment.MAX_BYTES + 1);
        }
        String preview = "";
        BufferedImage image = resized(data, 192);
        if (image != null) {
            for (int edge : new int[]{192, 128, 88, 56, 36}) {
                var out = new ByteArrayOutputStream();
                ImageIO.write(scale(image, edge), "jpeg", out);
                if (out.size() <= 2700) {
                    preview = Base64.getEncoder().encodeToString(out.toByteArray());
                    break;
                }
            }
        }
        return new Upload(new Attachment(path.getFileName().toString(), data.length, preview), data);
    }

    // Check dimensions before decoding and subsample large photos. Unknown formats
    // remain downloadable as ordinary files, irrespective of their extension.
    private static BufferedImage resized(byte[] bytes, int edge) {
        try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) return null;
            var reader = readers.next();
            try {
                String type = reader.getFormatName();
                if (!type.equalsIgnoreCase("jpeg") && !type.equalsIgnoreCase("png")) return null;
                reader.setInput(stream, true, true);
                int w = reader.getWidth(0), h = reader.getHeight(0);
                if (w <= 0 || h <= 0 || (long) w * h > 40000000L) return null;
                var params = reader.getDefaultReadParam();
                int step = Math.max(1, Math.max(w, h) / (2 * edge));
                params.setSourceSubsampling(step, step, 0, 0);
                return scale(reader.read(0, params), edge);
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException invalid) {
            return null;
        }
    }

    private static BufferedImage scale(BufferedImage image, int edge) {
        double ratio = Math.min(1, (double) edge / Math.max(image.getWidth(), image.getHeight()));
        int w = Math.max(1, (int) Math.round(image.getWidth() * ratio));
        int h = Math.max(1, (int) Math.round(image.getHeight() * ratio));
        var output = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        var g = output.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(image, 0, 0, w, h, Color.WHITE, null);
        } finally {
            g.dispose();
        }
        return output;
    }

    private static ImageView view(BufferedImage image) {
        int w = image.getWidth(), h = image.getHeight();
        var pixels = new WritableImage(w, h);
        pixels.getPixelWriter().setPixels(0, 0, w, h, PixelFormat.getIntArgbInstance(),
                image.getRGB(0, 0, w, h, null, 0, w), 0, w);
        return new ImageView(pixels);
    }

    public static void save(Path destination, byte[] data) throws IOException {
        // Write beside the chosen file so a failed write leaves its old contents intact.
        Path temp = Files.createTempFile(destination.toAbsolutePath().getParent(), ".loqui-", ".part");
        try {
            Files.write(temp, data);
            Files.move(temp, destination, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    public static VBox card(ChatBackend backend, int messageId, Attachment file) {
        var name = new Label(file.name());
        name.setMaxWidth(230);
        name.setTextOverrun(OverrunStyle.CENTER_ELLIPSIS);
        name.setTooltip(new Tooltip(file.name()));
        name.getStyleClass().add("bubble-text");
        String size = file.size() < 1024 ? file.size() + " octets" :
                file.size() < 1048576 ? "%.1f Ko".formatted(file.size() / 1024.0)
                        : "%.1f Mo".formatted(file.size() / 1048576.0);
        var status = new Label(size);
        status.getStyleClass().add("bubble-time");
        var save = new Button("Enregistrer…");
        save.getStyleClass().add("file-action");
        var actions = new HBox(10, save, status);
        actions.setAlignment(Pos.CENTER_LEFT);
        var card = new VBox(6, name, actions);
        card.getStyleClass().add("attachment");
        save.setOnAction(event -> {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Enregistrer la pièce jointe");
            chooser.setInitialFileName(file.name());
            var destination = chooser.showSaveDialog(card.getScene().getWindow());
            if (destination == null) return;
            status.setText("Réception…");
            card.setDisable(true);
            backend.downloadFile(messageId, file.size()).thenAcceptAsync(bytes -> {
                try {
                    save(destination.toPath(), bytes);
                } catch (IOException error) {
                    throw new CompletionException(error);
                }
            }).whenComplete((ignored, error) -> Platform.runLater(() -> {
                card.setDisable(false);
                status.setText(error == null ? "Enregistré" : "Échec du téléchargement");
            }));
        });
        if (!file.preview().isEmpty()) {
            var thumbnail = new Button("Voir l’image");
            thumbnail.getStyleClass().add("file-preview");
            thumbnail.setAccessibleText("Agrandir " + file.name());
            card.getChildren().addFirst(thumbnail);
            CompletableFuture.supplyAsync(() -> resized(Base64.getDecoder().decode(file.preview()), 192))
                    .thenAccept(image -> Platform.runLater(() -> {
                        if (image == null) card.getChildren().remove(thumbnail);
                        else {
                            thumbnail.setText("");
                            thumbnail.setGraphic(view(image));
                        }
                    }));
            thumbnail.setOnAction(event -> {
                card.setDisable(true);
                status.setText("Réception…");
                Window owner = card.getScene().getWindow();
                backend.downloadFile(messageId, file.size()).thenApplyAsync(data -> resized(data, 900))
                        .whenComplete((image, error) -> Platform.runLater(() -> {
                            card.setDisable(false);
                            if (card.getScene() == null || !owner.isShowing()) return;
                            status.setText(image == null ? "Aperçu indisponible" : size);
                            if (image == null) return;
                            var dialog = new Dialog<Void>();
                            dialog.initOwner(owner);
                            dialog.setTitle(file.name());
                            var picture = view(image);
                            picture.setPreserveRatio(true);
                            picture.setFitWidth(Math.min(image.getWidth(), owner.getWidth() * .84));
                            picture.setFitHeight(Math.min(image.getHeight(), owner.getHeight() * .76));
                            dialog.getDialogPane().setContent(picture);
                            dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
                            Styles.apply(dialog.getDialogPane().getScene());
                            dialog.show();
                        }));
            });
        }
        return card;
    }
}
