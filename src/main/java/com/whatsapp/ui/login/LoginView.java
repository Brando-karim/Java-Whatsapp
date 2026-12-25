package com.whatsapp.ui.login;

import com.whatsapp.ui.core.ChatBackend;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

public class LoginView {

    private final VBox root;
    private boolean loginInProgress;

    public LoginView(ChatBackend backend, Runnable onLoginSuccess) {
        Label title = new Label("WhatsApp");
        title.getStyleClass().add("login-title");

        Label subtitle = new Label("Connectez-vous à votre compte");
        subtitle.getStyleClass().add("login-subtitle");

        VBox header = new VBox(4, title, subtitle);
        header.setAlignment(Pos.CENTER);

        TextField emailField = new TextField();
        emailField.setPromptText("Adresse e-mail");

        PasswordField passwordField = new PasswordField();
        passwordField.setPromptText("Mot de passe");

        Button loginButton = new Button("Se connecter");
        loginButton.getStyleClass().add("primary-button");
        loginButton.setMaxWidth(Double.MAX_VALUE);

        Label errorLabel = new Label();
        errorLabel.getStyleClass().add("error-label");
        errorLabel.setWrapText(true);

        loginButton.setOnAction(e -> {
            if (loginInProgress) {
                return;
            }

            String email = emailField.getText().trim();
            String password = passwordField.getText();

            if (email.isEmpty() || password.isEmpty()) {
                errorLabel.setText("Remplissez tous les champs.");
                return;
            }

            loginInProgress = true;
            loginButton.setDisable(true);
            errorLabel.setText("");

            Task<Boolean> loginTask = new Task<>() {
                @Override
                protected Boolean call() throws Exception {
                    ChatBackend.LoginResult result =
                            backend.loginWithResult(email, password);
                    if (result.status() != ChatBackend.LoginStatus.SUCCESS) {
                        throw new LoginFailure(result);
                    }
                    return true;
                }
            };

            loginTask.setOnSucceeded(event -> {
                loginInProgress = false;
                if (loginTask.getValue()) {
                    onLoginSuccess.run();
                } else {
                    errorLabel.setText("Identifiants incorrects.");
                    loginButton.setDisable(false);
                }
            });

            loginTask.setOnFailed(event -> {
                loginInProgress = false;
                Throwable failure = loginTask.getException();
                if (failure instanceof LoginFailure loginFailure) {
                    ChatBackend.LoginResult result = loginFailure.result();
                    errorLabel.setText(switch (result.status()) {
                        case UNKNOWN_EMAIL ->
                                "Cet email n'est pas enregistré.";
                        case INVALID_CREDENTIALS ->
                                "Mot de passe incorrect.";
                        case SERVER_ERROR ->
                                "Le serveur a refusé la connexion.";
                        case SUCCESS ->
                                "Authentification inattendue.";
                    });
                } else {
                    errorLabel.setText("Impossible de contacter le serveur. Réessayez.");
                }
                loginButton.setDisable(false);
            });

            Thread loginThread = new Thread(loginTask, "chat-login");
            loginThread.setDaemon(true);
            loginThread.start();
        });

        Runnable triggerLogin = () -> loginButton.fire();
        emailField.setOnAction(e -> triggerLogin.run());
        passwordField.setOnAction(e -> triggerLogin.run());

        VBox card = new VBox(14, header, emailField, passwordField, loginButton, errorLabel);
        card.setAlignment(Pos.CENTER);
        card.setMaxWidth(340);
        card.getStyleClass().add("login-card");

        root = new VBox(card);
        root.setPadding(new Insets(28));
        root.setAlignment(Pos.CENTER);
        root.getStyleClass().add("login-root");
    }

    public Parent getRoot() {
        return root;
    }

    private static final class LoginFailure extends RuntimeException {
        private final ChatBackend.LoginResult result;

        private LoginFailure(ChatBackend.LoginResult result) {
            super("Login rejected.");
            this.result = result;
        }

        private ChatBackend.LoginResult result() {
            return result;
        }
    }
}
