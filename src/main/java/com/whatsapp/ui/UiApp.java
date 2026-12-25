package com.whatsapp.ui;

import com.whatsapp.ui.core.ChatBackend;
import com.whatsapp.ui.core.SocketChatBackend;
import com.whatsapp.ui.login.LoginView;
import com.whatsapp.ui.main.MainView;
import com.whatsapp.ui.util.Styles;
import java.io.IOException;
import javafx.application.Application;
import javafx.scene.Scene;
import javafx.stage.Stage;

/**
 * UI entry point (login -> main window) using server authentication and messaging.
 * The team entry point stays com.whatsapp.App (do not edit it).
 */
public class UiApp extends Application {

    private ChatBackend backend;
    private MainView mainView;

    @Override
    public void start(Stage stage) {
        backend = new SocketChatBackend();
        showLogin(stage);
        stage.show();
    }

    private void showLogin(Stage stage) {
        if (mainView != null) {
            mainView.dispose();
            mainView = null;
        }
        LoginView login = new LoginView(backend, () -> showMain(stage));
        Scene scene = new Scene(login.getRoot(), 420, 480);
        Styles.apply(scene);
        stage.setTitle("WhatsApp - Connexion");
        stage.setScene(scene);
    }

    private void showMain(Stage stage) {
        if (mainView != null) {
            mainView.dispose();
        }
        mainView = new MainView(backend, () -> showLogin(stage));
        Scene scene = new Scene(mainView.getRoot(), 980, 650);
        Styles.apply(scene);

        stage.setTitle("WhatsApp - " + backend.getCurrentUserName());
        stage.setScene(scene);
        stage.centerOnScreen();
    }

    @Override
    public void stop() throws IOException {
        if (mainView != null) {
            mainView.dispose();
            mainView = null;
        }
        if (backend != null) {
            backend.close();
            backend = null;
        }
    }
}
