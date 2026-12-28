package com.whatsapp.ui.login;

import com.whatsapp.ui.core.ChatBackend;
import javafx.beans.binding.StringExpression;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import com.whatsapp.protocol.AuthenticationProtocol;
import javafx.scene.control.Hyperlink;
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
    private final Label subtitle = new Label();
    private boolean loginInProgress;
    private boolean signingUp;

    public LoginView(ChatBackend backend, Runnable onLoginSuccess) {
        ImageView emblem = new ImageView(new Image(
                LoginView.class.getResource("/images/loqui.png").toExternalForm(), 176, 176, true, true));
        emblem.setFitWidth(88);
        emblem.setPreserveRatio(true);
        emblem.getStyleClass().add("brand-mark");
        Label title = new Label("LOQUI", emblem);
        title.setGraphicTextGap(6);
        title.getStyleClass().add("login-title");

        subtitle.getStyleClass().add("login-subtitle");

        VBox header = new VBox(4, title, subtitle);
        VBox.setMargin(header, new Insets(0, 0, 10, 0));
        header.setAlignment(Pos.CENTER);

        TextField emailField = new TextField();
        emailField.setPromptText("Adresse e-mail ou téléphone");
        TextField name = new TextField();
        name.setPromptText("Nom complet");
        TextField phone = new TextField();
        phone.setPromptText("Téléphone international (facultatif)");
        PasswordField confirm = new PasswordField();
        confirm.setPromptText("Confirmer le mot de passe");
        Hyperlink toggle = new Hyperlink("Créer un compte");

        PasswordField passwordField = new PasswordField();
        passwordField.setPromptText("Mot de passe");

        Button loginButton = new Button("Se connecter");
        loginButton.getStyleClass().add("primary-button");
        loginButton.setMaxWidth(Double.MAX_VALUE);

        Label errorLabel = new Label();
        errorLabel.getStyleClass().add("error-label");
        errorLabel.setWrapText(true);
        errorLabel.visibleProperty().bind(errorLabel.textProperty().isNotEmpty());
        errorLabel.managedProperty().bind(errorLabel.visibleProperty());

        Runnable updateForm = () -> {
            for (TextField field : java.util.List.of(name, phone, confirm)) {
                field.setVisible(signingUp);
                field.setManaged(signingUp);
                field.clear();
            }
            passwordField.clear();
            errorLabel.setText("");
            subtitle.setText(signingUp ? "Créez votre compte" : "Connectez-vous à votre compte");
            emailField.setPromptText(signingUp ? "Adresse e-mail" : "Adresse e-mail ou téléphone");
            passwordField.setPromptText(signingUp ? "Mot de passe (10 caractères min.)" : "Mot de passe");
            loginButton.setText(signingUp ? "Créer mon compte" : "Se connecter");
            toggle.setText(signingUp ? "Déjà inscrit ? Se connecter" : "Créer un compte");
            toggle.setVisited(false);
        };
        toggle.setOnAction(e -> {
            signingUp = !signingUp;
            updateForm.run();
        });
        updateForm.run();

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

            String fullName = name.getText().strip();
            String number = phone.getText().strip();
            boolean register = signingUp;
            if (register) {
                String error = AuthenticationProtocol.validationError(fullName, email, number, password);
                if (error != null || !password.equals(confirm.getText())) {
                    errorLabel.setText(error != null ? error : "Les mots de passe ne correspondent pas.");
                    return;
                }
            }
            toggle.setDisable(true);
            loginInProgress = true;
            loginButton.setDisable(true);
            errorLabel.setText("");

            Task<Boolean> loginTask = new Task<>() {
                @Override
                protected Boolean call() throws Exception {
                    ChatBackend.LoginResult result =
                            register ? backend.register(fullName, email, number, password)
                                    : backend.loginWithResult(email, password);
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
                toggle.setDisable(false);
                Throwable failure = loginTask.getException();
                if (failure instanceof LoginFailure loginFailure) {
                    ChatBackend.LoginResult result = loginFailure.result();
                    errorLabel.setText(register ? result.message() : switch (result.status()) {
                        case UNKNOWN_EMAIL ->
                                "Adresse ou numéro inconnu.";
                        case INVALID_CREDENTIALS ->
                                "Mot de passe incorrect.";
                        case SERVER_ERROR ->
                                result.message();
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

        confirm.setOnAction(e -> triggerLogin.run());
        VBox card = new VBox(12, header, name, emailField, phone, passwordField, confirm,
                loginButton, toggle, errorLabel);
        card.setAlignment(Pos.CENTER);
        card.setMaxWidth(374);
        card.getStyleClass().add("login-card");

        root = new VBox(card);
        root.setPadding(new Insets(18));
        root.setAlignment(Pos.CENTER);
        root.getStyleClass().add("login-root");
    }

    public StringExpression windowTitle() {
        return javafx.beans.binding.Bindings.concat("LOQUI - ", subtitle.textProperty());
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
