package com.whatsapp.ui.login;

import com.whatsapp.ui.core.ChatBackend;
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

    public LoginView(ChatBackend backend, Runnable onLoginSuccess) {
        Label title = new Label("WhatsApp");
        title.getStyleClass().add("login-title");

        TextField phoneField = new TextField();
        phoneField.setPromptText("Numéro de téléphone (10 chiffres)");

        PasswordField passwordField = new PasswordField();
        passwordField.setPromptText("Mot de passe");

        Button loginButton = new Button("Se connecter");
        loginButton.getStyleClass().add("primary-button");
        loginButton.setMaxWidth(Double.MAX_VALUE);

        Label errorLabel = new Label();
        errorLabel.getStyleClass().add("error-label");

        loginButton.setOnAction(e -> {
            String phone = phoneField.getText().trim();
            String password = passwordField.getText();

            if (phone.isEmpty() || password.isEmpty()) {
                errorLabel.setText("Remplissez tous les champs.");
                return;
            }
            if (!phone.matches("\\d{10}")) {
                errorLabel.setText("Le numéro doit contenir 10 chiffres.");
                return;
            }
            // TODO: with the real backend, call login() on a background thread
            // and come back with Platform.runLater (network must not block the UI).
            if (backend.login(phone, password)) {
                errorLabel.setText("");
                onLoginSuccess.run();
            } else {
                errorLabel.setText("Identifiants incorrects.");
            }
        });

        root = new VBox(12, title, phoneField, passwordField, loginButton, errorLabel);
        root.setPadding(new Insets(30));
        root.setAlignment(Pos.CENTER);
        root.getStyleClass().add("login-root");
    }

    public Parent getRoot() {
        return root;
    }
}
