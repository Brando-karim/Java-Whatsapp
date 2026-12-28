package com.whatsapp.ui.call;

import com.whatsapp.ui.util.Styles;

import com.whatsapp.call.CallType;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/** Fenetre de reunion : grille avec une vignette par participant. */
public class MeetingWindow {
    private final Stage stage = new Stage();
    private final FlowPane grid = new FlowPane(10, 10);
    private final Map<String, ImageView> views = new HashMap<>();
    private final Map<String, VBox> tiles = new HashMap<>();
    private final String me;
    private final Runnable onLeave;
    private boolean closed;

    public MeetingWindow(String room, String me, CallType type, Runnable onLeave,
                         Consumer<Boolean> onMute, Consumer<Boolean> onCamera) {
        this.me = me;
        this.onLeave = onLeave;

        grid.setPadding(new Insets(10));
        grid.getStyleClass().add("call-stage");
        grid.setPrefWrapLength(700);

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
        Button leaveBtn = new Button("Quitter la reunion");
        leaveBtn.getStyleClass().add("end-call");
        leaveBtn.setOnAction(e -> leave());

        HBox controls = new HBox(10, muteBtn, camBtn, leaveBtn);
        controls.setAlignment(Pos.CENTER);
        controls.setPadding(new Insets(10));

        BorderPane root = new BorderPane();
        root.setCenter(grid);
        root.setBottom(controls);
        controls.getStyleClass().add("call-controls");

        stage.setTitle("LOQUI - Reunion : " + room);
        stage.setScene(new Scene(root, 760, 520));
        Styles.apply(stage.getScene());
        stage.setOnCloseRequest(e -> leave());

        addParticipant(me);
    }

    public void show() {
        stage.show();
    }

    /** A appeler depuis le thread JavaFX. */
    public void addParticipant(String name) {
        if (tiles.containsKey(name)) {
            return;
        }
        ImageView view = new ImageView();
        view.setFitWidth(320);
        view.setFitHeight(240);
        view.setPreserveRatio(true);
        StackPane frame = new StackPane(view);
        frame.setPrefSize(320, 240);
        frame.getStyleClass().add("call-frame");
        Label label = new Label(name.equals(me) ? name + " (moi)" : name);
        label.getStyleClass().add("call-caption");
        VBox tile = new VBox(4, frame, label);
        views.put(name, view);
        tiles.put(name, tile);
        grid.getChildren().add(tile);
    }

    /** A appeler depuis le thread JavaFX. */
    public void removeParticipant(String name) {
        VBox tile = tiles.remove(name);
        views.remove(name);
        if (tile != null) {
            grid.getChildren().remove(tile);
        }
    }

    /** Image JPEG d'un participant. Peut etre appele depuis n'importe quel thread. */
    public void updateFrame(String name, byte[] jpeg) {
        Image img = new Image(new ByteArrayInputStream(jpeg));
        Platform.runLater(() -> {
            addParticipant(name);
            views.get(name).setImage(img);
        });
    }

    private void leave() {
        if (closed) {
            return;
        }
        onLeave.run();
        closeSilently();
    }

    public void closeSilently() {
        if (closed) {
            return;
        }
        closed = true;
        stage.close();
    }
}
