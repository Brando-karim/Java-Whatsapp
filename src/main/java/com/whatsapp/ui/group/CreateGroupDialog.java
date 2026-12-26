package com.whatsapp.ui.group;

import com.whatsapp.ui.core.ContactItem;
import com.whatsapp.ui.util.Styles;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.SelectionMode;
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
        Stage dialog = new Stage();
        dialog.initOwner(owner);
        dialog.initModality(Modality.WINDOW_MODAL);
        dialog.setTitle("Créer un groupe");

        Label title = new Label("Nouveau groupe");
        title.getStyleClass().add("dialog-title");

        TextField nameField = new TextField();
        nameField.setPromptText("Nom du groupe");

        ListView<ContactItem> list = new ListView<>();
        list.getStyleClass().add("contact-list");
        list.getItems().addAll(contacts);
        list.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        list.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(ContactItem contact, boolean empty) {
                super.updateItem(contact, empty);
                String identifier = contact == null
                        ? ""
                        : contact.userId() != null
                                ? "ID " + contact.userId()
                                : contact.mockConversationKey();
                setText(empty || contact == null
                        ? null
                        : contact.name() + " (" + identifier + ")");
            }
        });

        Label hint = new Label(
                "Choisir au moins un membre (Ctrl + clic pour en sélectionner plusieurs)");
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
            List<ContactItem> chosen = List.copyOf(list.getSelectionModel().getSelectedItems());
            if (name.isEmpty()) {
                errorLabel.setText("Donnez un nom au groupe.");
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
