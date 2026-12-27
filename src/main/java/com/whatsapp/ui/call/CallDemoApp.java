package com.whatsapp.ui.call;

import com.whatsapp.ui.util.Styles;

import com.whatsapp.call.CallServer;
import com.whatsapp.call.CallType;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

/**
 * Application de test pour appels et reunions (independante du chat).
 * Lancer CallDemoLauncher (2 ou 3 fois) apres avoir lance CallServer.
 */
public class CallDemoApp extends Application {
    private CallController controller;

    @Override
    public void start(Stage stage) {
        TextField hostField = new TextField("localhost");
        TextField portField = new TextField(String.valueOf(CallServer.DEFAULT_PORT));
        TextField userField = new TextField();
        userField.setPromptText("Votre nom (ex: alice)");
        Button connectBtn = new Button("Se connecter");

        TextField targetField = new TextField();
        targetField.setPromptText("Utilisateur a appeler");
        Button audioBtn = new Button("Appel audio");
        Button videoBtn = new Button("Appel video");

        TextField roomField = new TextField("salle1");
        Button meetAudioBtn = new Button("Reunion audio");
        Button meetVideoBtn = new Button("Reunion video");

        TextArea logArea = new TextArea();
        logArea.setEditable(false);
        logArea.setPrefRowCount(8);

        audioBtn.setDisable(true);
        videoBtn.setDisable(true);
        meetAudioBtn.setDisable(true);
        meetVideoBtn.setDisable(true);

        GridPane form = new GridPane();
        form.setHgap(8);
        form.setVgap(8);
        form.addRow(0, new Label("Serveur"), hostField, new Label("Port"), portField);
        form.addRow(1, new Label("Nom"), userField, connectBtn);

        VBox root = new VBox(10, form,
                new HBox(8, targetField, audioBtn, videoBtn),
                new HBox(8, roomField, meetAudioBtn, meetVideoBtn),
                logArea);
        root.setPadding(new Insets(12));

        connectBtn.setOnAction(e -> {
            String name = userField.getText().trim();
            if (name.isEmpty()) {
                logArea.appendText("Entrez un nom d'utilisateur\n");
                return;
            }
            controller = new CallController(name,
                    msg -> Platform.runLater(() -> logArea.appendText(msg + "\n")));
            try {
                controller.connect(hostField.getText().trim(), Integer.parseInt(portField.getText().trim()));
                connectBtn.setDisable(true);
                audioBtn.setDisable(false);
                videoBtn.setDisable(false);
                meetAudioBtn.setDisable(false);
                meetVideoBtn.setDisable(false);
                stage.setTitle("LOQUI - Appels - " + name);
            } catch (Exception ex) {
                logArea.appendText("Connexion impossible : " + ex.getMessage() + "\n");
            }
        });
        audioBtn.setOnAction(e -> controller.startCall(targetField.getText().trim(), CallType.AUDIO));
        videoBtn.setOnAction(e -> controller.startCall(targetField.getText().trim(), CallType.VIDEO));
        meetAudioBtn.setOnAction(e -> controller.joinMeeting(roomField.getText().trim(), CallType.AUDIO));
        meetVideoBtn.setOnAction(e -> controller.joinMeeting(roomField.getText().trim(), CallType.VIDEO));

        stage.setTitle("LOQUI - Appels - test");
        stage.setScene(new Scene(root, 520, 380));
        Styles.apply(stage.getScene());
        stage.setOnCloseRequest(e -> {
            if (controller != null) {
                controller.disconnect();
            }
            Platform.exit();
            System.exit(0);
        });
        stage.show();
    }
}
