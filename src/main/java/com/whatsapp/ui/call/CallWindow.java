package com.whatsapp.ui.call;

import com.whatsapp.ui.util.Styles;

import com.whatsapp.call.CallType;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.io.ByteArrayInputStream;
import java.util.function.Consumer;

/** Fenetre d'appel 1-a-1 : video, duree, boutons micro / camera / raccrocher. */
public class CallWindow {
    private final Stage stage = new Stage();
    private final ImageView remoteView = new ImageView();
    private final ImageView localView = new ImageView();
    private final Label timerLabel = new Label("00:00");
    private final Timeline timer;
    private final Runnable onHangup;
    private int seconds;
    private boolean closed;

    /**
     * @param onHangup action quand l'utilisateur raccroche ou ferme la fenetre
     * @param onMute   recoit true quand le micro est coupe
     * @param onCamera recoit true quand la camera est activee
     */
    public CallWindow(String peer, CallType type, Runnable onHangup,
                      Consumer<Boolean> onMute, Consumer<Boolean> onCamera) {
        this.onHangup = onHangup;

        remoteView.setFitWidth(640);
        remoteView.setFitHeight(400);
        remoteView.setPreserveRatio(true);
        localView.setFitWidth(160);
        localView.setPreserveRatio(true);

        StackPane center = new StackPane();
        center.getStyleClass().add("call-stage");
        center.setPrefSize(640, 400);
        Label placeholder = new Label(type == CallType.VIDEO
                ? "En attente de la video de " + peer + "..."
                : "Appel audio avec " + peer);
        placeholder.getStyleClass().add("call-placeholder");
        center.getChildren().add(placeholder);
        if (type == CallType.VIDEO) {
            center.getChildren().addAll(remoteView, localView);
            StackPane.setAlignment(localView, Pos.BOTTOM_RIGHT);
            StackPane.setMargin(localView, new Insets(10));
        }

        Button muteBtn = new Button("Couper le micro");
        muteBtn.setOnAction(e -> {
            boolean muted = muteBtn.getText().equals("Couper le micro");
            muteBtn.setText(muted ? "Activer le micro" : "Couper le micro");
            onMute.accept(muted);
        });
        Button camBtn = new Button("Couper la camera");
        camBtn.setVisible(type == CallType.VIDEO);
        camBtn.setManaged(type == CallType.VIDEO);
        camBtn.setOnAction(e -> {
            boolean enable = camBtn.getText().equals("Activer la camera");
            camBtn.setText(enable ? "Couper la camera" : "Activer la camera");
            onCamera.accept(enable);
        });
        Button hangupBtn = new Button("Raccrocher");
        hangupBtn.getStyleClass().add("end-call");
        hangupBtn.setOnAction(e -> hangup());

        HBox controls = new HBox(10, timerLabel, muteBtn, camBtn, hangupBtn);
        controls.setAlignment(Pos.CENTER);
        controls.setPadding(new Insets(10));

        BorderPane root = new BorderPane();
        root.setCenter(center);
        root.setBottom(controls);
        controls.getStyleClass().add("call-controls");

        stage.setTitle("LOQUI - " + (type == CallType.VIDEO ? "Appel video" : "Appel audio") + " - " + peer);
        stage.setScene(new Scene(root));
        Styles.apply(stage.getScene());
        stage.setOnCloseRequest(e -> hangup());

        timer = new Timeline(new KeyFrame(Duration.seconds(1), e -> {
            seconds++;
            timerLabel.setText(String.format("%02d:%02d", seconds / 60, seconds % 60));
        }));
        timer.setCycleCount(Timeline.INDEFINITE);
    }

    public void show() {
        stage.show();
        timer.play();
    }

    /** Image distante (JPEG). Peut etre appele depuis n'importe quel thread. */
    public void updateRemote(byte[] jpeg) {
        Image img = new Image(new ByteArrayInputStream(jpeg));
        Platform.runLater(() -> remoteView.setImage(img));
    }

    /** Apercu de sa propre camera (JPEG). */
    public void updateLocal(byte[] jpeg) {
        Image img = new Image(new ByteArrayInputStream(jpeg));
        Platform.runLater(() -> localView.setImage(img));
    }

    private void hangup() {
        if (closed) {
            return;
        }
        onHangup.run();
        closeSilently();
    }

    /** Ferme la fenetre sans declencher onHangup (ex. l'autre a raccroche). */
    public void closeSilently() {
        if (closed) {
            return;
        }
        closed = true;
        timer.stop();
        stage.close();
    }
}
