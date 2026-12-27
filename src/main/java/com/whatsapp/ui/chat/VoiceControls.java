package com.whatsapp.ui.chat;

import com.whatsapp.media.VoiceAudio;
import com.whatsapp.media.VoiceNote;
import com.whatsapp.ui.util.Icons;
import com.whatsapp.ui.util.Styles;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/** One recorder or player at a time per signed-in session. */
public final class VoiceControls {
    private static final String PLAY = "M6 3L20 12L6 21Z";
    private static final String STOP = "M5 5H19V19H5Z";
    private Dialog<String> recorder;
    private Runnable stopPlayback;
    private Button activePlayer;

    public void close() {
        if (recorder != null) recorder.close();
        stop();
    }

    private void stop() {
        if (stopPlayback != null) stopPlayback.run();
    }

    public Optional<String> record(Window owner, String recipient) {
        stop();
        Dialog<String> dialog = new Dialog<>();
        recorder = dialog;
        dialog.initOwner(owner);
        dialog.setTitle("LOQUI - Message vocal");
        var pane = dialog.getDialogPane();
        Styles.apply(pane.getScene());
        var send = new ButtonType("Envoyer", ButtonBar.ButtonData.OK_DONE);
        pane.getButtonTypes().addAll(new ButtonType("Annuler", ButtonBar.ButtonData.CANCEL_CLOSE), send);
        var submit = pane.lookupButton(send);
        submit.getStyleClass().add("primary-button");
        submit.setDisable(true);

        var title = new Label("Message vocal");
        title.getStyleClass().add("dialog-title");
        var target = new Label("Pour " + recipient);
        target.setMaxWidth(310);
        var status = new Label("Ouverture du microphone…");
        var progress = new ProgressBar(0);
        progress.setPrefWidth(280);
        var finish = new Button("Arrêter");
        finish.getStyleClass().add("secondary-button");
        finish.setDisable(true);
        var content = new VBox(12, title, target, status, progress, finish);
        content.setPrefWidth(340);
        content.setAlignment(Pos.CENTER);
        pane.setContent(content);

        var stopped = new AtomicBoolean();
        finish.setOnAction(e -> {
            stopped.set(true);
            finish.setDisable(true);
        });
        dialog.setOnHidden(e -> {
            stopped.set(true);
            stop();
            recorder = null;
        });
        dialog.setOnShown(e -> Thread.startVirtualThread(() -> {
            try {
                String note = VoiceAudio.record(stopped::get, count -> Platform.runLater(() -> {
                    if (stopped.get() || recorder != dialog) return;
                    finish.setDisable(false);
                    progress.setProgress((double) count / VoiceNote.MAX_SAMPLES);
                    status.setText("Enregistrement   " + duration(count) + " / " + duration(VoiceNote.MAX_SAMPLES));
                }));
                Platform.runLater(() -> {
                    if (recorder != dialog) return;
                    if (note == null) {
                        content.getChildren().setAll(title, new Label("Message trop court. Réessayez."));
                        return;
                    }
                    content.getChildren().setAll(title, target, player(note));
                    dialog.setResultConverter(button -> button == send ? note : null);
                    submit.setDisable(false);
                });
            } catch (Exception failure) {
                Platform.runLater(() -> content.getChildren().setAll(title,
                        new Label("Microphone indisponible. Vérifiez vos réglages.")));
            }
        }));
        dialog.setResultConverter(button -> null);
        return dialog.showAndWait();
    }

    private static String duration(int samples) {
        return "0:%02d".formatted(samples / VoiceNote.RATE);
    }

    public HBox player(String note) {
        int length = VoiceNote.sampleCount(note);
        var button = new Button();
        button.getStyleClass().add("voice-button");
        Icons.decorate(button, PLAY, "Écouter le message vocal");
        var bar = new ProgressBar(0);
        bar.setPrefWidth(104);
        String total = duration(Math.max(length, VoiceNote.RATE));
        var time = new Label(total);
        var row = new HBox(8, button, bar, time);
        row.setAlignment(Pos.CENTER_LEFT);
        button.setOnAction(event -> {
            boolean playing = activePlayer == button;
            stop();
            if (playing) return;
            var stopped = new AtomicBoolean();
            activePlayer = button;
            Icons.decorate(button, STOP, "Arrêter la lecture");
            time.setText("0:00");
            stopPlayback = () -> {
                stopped.set(true);
                stopPlayback = null;
                activePlayer = null;
                Icons.decorate(button, PLAY, "Écouter le message vocal");
                time.setText(total);
                bar.setProgress(0);
            };
            Thread.startVirtualThread(() -> {
                try {
                    VoiceAudio.play(note, stopped::get, count -> Platform.runLater(() -> {
                        if (stopped.get()) return;
                        bar.setProgress((double) count / length);
                        time.setText(duration(count));
                    }));
                    Platform.runLater(() -> { if (!stopped.get()) stop(); });
                } catch (Exception failure) {
                    Platform.runLater(() -> {
                        if (stopped.get()) return;
                        stop();
                        time.setText("Son indisponible");
                    });
                }
            });
        });
        return row;
    }
}
