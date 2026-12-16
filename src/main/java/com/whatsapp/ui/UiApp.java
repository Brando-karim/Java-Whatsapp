package com.whatsapp.ui;

import com.whatsapp.ui.core.ChatBackend;
import com.whatsapp.ui.core.MockChatBackend;
import com.whatsapp.ui.login.LoginView;
import com.whatsapp.ui.main.MainView;
import com.whatsapp.ui.util.Styles;
import javafx.application.Application;
import javafx.scene.Scene;
import javafx.stage.Stage;

/**
 * UI-only entry point (login -> main window) running on the mock backend.
 * The team entry point stays com.whatsapp.App (do not edit it).
 */
public class UiApp extends Application {

    @Override
    public void start(Stage stage) {
        ChatBackend backend = new MockChatBackend(); // TODO: replace by the real adapter later

        LoginView login = new LoginView(backend, () -> showMain(stage, backend));
        Scene scene = new Scene(login.getRoot(), 360, 420);
        Styles.apply(scene);

        stage.setTitle("WhatsApp - Connexion");
        stage.setScene(scene);
        stage.show();
    }

    private void showMain(Stage stage, ChatBackend backend) {
        MainView main = new MainView(backend);
        Scene scene = new Scene(main.getRoot(), 900, 600);
        Styles.apply(scene);

        stage.setTitle("WhatsApp - " + backend.getCurrentUserName());
        stage.setScene(scene);
        stage.centerOnScreen();
    }
}
