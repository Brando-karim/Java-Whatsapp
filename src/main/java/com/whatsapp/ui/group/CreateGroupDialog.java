package com.whatsapp.ui.group;

import com.whatsapp.ui.core.ContactItem;
import com.whatsapp.ui.profile.Avatars;
import com.whatsapp.ui.util.Styles;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.List;
import java.util.function.BiConsumer;

/** Modal dialog to create a group: a name + at least 2 members. */
public final class CreateGroupDialog {

    private CreateGroupDialog() {
    }

    public static void show(Window owner,
                            List<ContactItem> contacts,
                            BiConsumer<String, List<ContactItem>> onCreate) {
        show(owner, contacts, onCreate, null);
    }

    public static void show(Window owner, List<ContactItem> contacts,
                            BiConsumer<String, List<ContactItem>> onCreate, Avatars avatars) {
        Stage dialog = new Stage();
        dialog.initOwner(owner);
        dialog.initModality(Modality.WINDOW_MODAL);
        dialog.setTitle("Créer un groupe");

        Label title = new Label("Nouveau groupe");
        title.getStyleClass().add("dialog-title");

        TextField nameField = new TextField();
        nameField.setPromptText("Nom du groupe");

        VBox choices = new VBox(10);
        choices.setPadding(new Insets(10));
        var boxes = contacts.stream().map(contact -> {
            CheckBox box = new CheckBox(contact.name() + " · ID " + contact.userId());
            if (avatars != null) box.setGraphic(avatars.user(contact.userId(), contact.name(), 30));
            choices.getChildren().add(box);
            return box;
        }).toList();
        ScrollPane list = new ScrollPane(choices);
        list.setFitToWidth(true);
        VBox.setVgrow(list, javafx.scene.layout.Priority.ALWAYS);
        Label hint = new Label(contacts.isEmpty() ? "Ajoutez des contacts avant de créer un groupe."
                : "Cochez les contacts à inviter. Vous serez ajouté automatiquement.");
        hint.setWrapText(true);
        hint.getStyleClass().add("dialog-hint");
        Label errorLabel = new Label();
        errorLabel.getStyleClass().add("error-label");

        Button createButton = new Button("Créer");
        createButton.getStyleClass().add("primary-button");
        Button cancelButton = new Button("Annuler");
        cancelButton.getStyleClass().add("secondary-button");
        cancelButton.setOnAction(e -> dialog.close());

        createButton.setOnAction(e -> {
            String name = nameField.getText().trim();
            List<ContactItem> chosen = java.util.stream.IntStream.range(0, boxes.size())
                    .filter(i -> boxes.get(i).isSelected()).mapToObj(contacts::get).toList();
            if (name.isEmpty() || name.length() > 100) {
                errorLabel.setText("Nom obligatoire, 100 caractères maximum.");
                return;
            }
            if (chosen.isEmpty()) {
                errorLabel.setText("Sélectionnez au moins un membre.");
                return;
            }
            onCreate.accept(name, chosen);
            dialog.close();
        });

        HBox buttons = new HBox(10, createButton, cancelButton);
        buttons.setAlignment(Pos.CENTER_RIGHT);

        VBox box = new VBox(12, title, nameField, hint, list, errorLabel, buttons);
        box.setPadding(new Insets(18));
        box.getStyleClass().add("dialog-root");

        Scene scene = new Scene(box, 380, 460);
        Styles.apply(scene);
        dialog.setScene(scene);
        dialog.showAndWait();
    }
}
