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
 * Launched by UiLauncher.
 */
public class UiApp extends Application {

    private ChatBackend backend;
    private MainView mainView;

    @Override
    public void start(Stage stage) {
        showLogin(stage);
        stage.show();
    }

    private void showLogin(Stage stage) {
        if (mainView != null) {
            mainView.dispose();
            mainView = null;
        }
        if (backend != null) {
            try {
                backend.close();
            } catch (IOException e) {
                System.err.println("Session close failed: " + e.getMessage());
            }
        }
        backend = new SocketChatBackend();
        LoginView login = new LoginView(backend, () -> showMain(stage));
        Scene scene = new Scene(login.getRoot(), 460, 620);
        Styles.apply(scene);
        stage.titleProperty().bind(login.windowTitle());
        stage.setScene(scene);
    }

    private void showMain(Stage stage) {
        if (mainView != null) {
            mainView.dispose();
        }
        mainView = new MainView(backend, () -> showLogin(stage));
        Scene scene = new Scene(mainView.getRoot(), 980, 650);
        Styles.apply(scene);

        stage.titleProperty().unbind();
        stage.setTitle("LOQUI - " + backend.getCurrentUserName());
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
