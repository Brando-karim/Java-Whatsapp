package com.whatsapp.ui.contact;

import com.whatsapp.ui.core.ContactItem;
import com.whatsapp.ui.util.Styles;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;
import java.util.function.IntFunction;

/** Fenêtre modale pour ajouter un contact par son identifiant utilisateur. */
public final class AddContactDialog {

    private AddContactDialog() {
    }

    public static void show(Window owner,
                            IntFunction<CompletionStage<ContactItem>> onSubmit,
                            Consumer<ContactItem> onAdded) {
        Stage dialog = new Stage();
        dialog.initOwner(owner);
        dialog.initModality(Modality.WINDOW_MODAL);
        dialog.setTitle("Ajouter un contact");

        Label title = new Label("Ajouter un contact");
        title.getStyleClass().add("dialog-title");

        Label hint = new Label("Entrez l'identifiant numérique de l'utilisateur à ajouter :");
        hint.setWrapText(true);
        hint.getStyleClass().add("dialog-hint");

        TextField idField = new TextField();
        idField.setPromptText("Ex : 2");

        Label errorLabel = new Label();
        errorLabel.setWrapText(true);
        errorLabel.getStyleClass().add("error-label");

        Button addButton = new Button("Ajouter");
        addButton.getStyleClass().add("primary-button");
        Button cancelButton = new Button("Annuler");
        cancelButton.getStyleClass().add("secondary-button");
        cancelButton.setOnAction(e -> dialog.close());

        Runnable submit = () -> {
            String raw = idField.getText().trim();
            int contactId;
            try {
                contactId = Integer.parseInt(raw);
            } catch (NumberFormatException ex) {
                errorLabel.setText("Veuillez saisir un identifiant numérique valide.");
                return;
            }
            if (contactId <= 0) {
                errorLabel.setText("L'identifiant doit être un nombre positif.");
                return;
            }

            errorLabel.setText("");
            addButton.setDisable(true);
            idField.setDisable(true);

            onSubmit.apply(contactId).whenComplete((contact, failure) -> Platform.runLater(() -> {
                if (failure != null) {
                    addButton.setDisable(false);
                    idField.setDisable(false);
                    errorLabel.setText(toUserMessage(failure));
                    return;
                }
                onAdded.accept(contact);
                dialog.close();
            }));
        };

        addButton.setOnAction(e -> submit.run());
        idField.setOnAction(e -> submit.run());

        HBox buttons = new HBox(10, addButton, cancelButton);
        buttons.setAlignment(Pos.CENTER_RIGHT);

        VBox box = new VBox(12, title, hint, idField, errorLabel, buttons);
        box.setPadding(new Insets(18));
        box.getStyleClass().add("dialog-root");

        Scene scene = new Scene(box, 360, 230);
        Styles.apply(scene);
        dialog.setScene(scene);
        dialog.showAndWait();
    }

    private static String toUserMessage(Throwable failure) {
        Throwable cause = failure instanceof CompletionException && failure.getCause() != null
                ? failure.getCause()
                : failure;
        String message = cause == null || cause.getMessage() == null ? "" : cause.getMessage();
        if (message.contains("INVALID_CONTACT")) {
            return "Utilisateur introuvable.";
        }
        if (message.contains("ALREADY_CONTACT")) {
            return "Ce contact est déjà dans votre liste.";
        }
        return "Impossible d'ajouter ce contact. Réessayez.";
    }
}
