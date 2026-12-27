package com.whatsapp.ui.profile;

import com.whatsapp.model.UserProfile;
import com.whatsapp.ui.core.ChatBackend;
import com.whatsapp.ui.util.Icons;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import java.io.File;
import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

/** The profile replaces the conversation list without disturbing the active chat. */
public final class ProfileView extends ScrollPane {
    private final ChatBackend backend;
    private final Label sidebarAvatar;
    private final Label avatar = new Label();
    private final Label name = new Label();
    private final Label account = new Label();
    private final Label email = new Label();
    private final Label phone = new Label();
    private final Label feedback = new Label();
    private final Button choose = new Button("Choisir une photo");
    private final Button remove = new Button("Retirer la photo");
    private final Button save = new Button("Enregistrer");
    private final Button back = new Button("Retour");
    private final Button retry = new Button("Réessayer");
    private UserProfile profile;
    private String preview;
    private boolean busy;

    public ProfileView(ChatBackend backend, Label sidebarAvatar, Runnable onBack) {
        this.backend = backend;
        this.sidebarAvatar = sidebarAvatar;
        getStyleClass().add("profile-page");
        setPrefWidth(310);
        setFitToWidth(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);

        Icons.decorate(back, "M20 12H3 M10 5l-7 7 7 7", "Retour aux discussions");
        back.getStyleClass().add("header-button");
        back.setOnAction(e -> {
            if (profile != null) preview(profile.photo());
            onBack.run();
        });
        Label title = new Label("Mon profil");
        title.getStyleClass().add("section-heading");
        HBox top = new HBox(14, back, title);
        top.setAlignment(Pos.CENTER_LEFT);
        avatar.getStyleClass().add("profile-avatar");
        name.getStyleClass().add("profile-name");
        name.setWrapText(true);
        account.getStyleClass().add("login-subtitle");
        VBox identity = new VBox(4, name, account);
        identity.setAlignment(Pos.CENTER);
        choose.getStyleClass().add("secondary-button");
        choose.setOnAction(e -> chooseFile());
        remove.getStyleClass().add("remove-photo");
        remove.setOnAction(e -> preview(null));
        save.getStyleClass().add("primary-button");
        save.setMaxWidth(Double.MAX_VALUE);
        save.setOnAction(e -> request(backend.updatePhoto(preview), true));
        retry.setOnAction(e -> request(backend.getProfile(), false));
        feedback.setWrapText(true);
        feedback.getStyleClass().add("profile-feedback");
        for (Button button : new Button[]{remove, retry, save}) {
            button.managedProperty().bind(button.visibleProperty());
        }
        VBox actions = new VBox(4, choose, remove);
        actions.setAlignment(Pos.CENTER);
        VBox content = new VBox(14, top, avatar, identity, actions, detail("Adresse e-mail", email), detail("Téléphone", phone), save, feedback, retry);
        content.getStyleClass().add("profile-content");
        content.setAlignment(Pos.TOP_CENTER);
        setContent(content);
        request(backend.getProfile(), false);
    }

    private static VBox detail(String caption, Label value) {
        Label label = new Label(caption);
        label.getStyleClass().add("profile-caption");
        value.setWrapText(true);
        VBox row = new VBox(4, label, value);
        row.getStyleClass().add("profile-detail");
        return row;
    }

    private void request(CompletionStage<UserProfile> result, boolean saving) {
        setBusy(true);
        feedback.setText(saving ? "Enregistrement…" : "Chargement…");
        result.whenComplete((data, failure) -> Platform.runLater(() -> {
            if (failure != null) {
                feedback.setText(saving ? "Enregistrement impossible. Réessayez."
                        : "Impossible de charger le profil.");
            } else {
                profile = data;
                name.setText(data.name());
                account.setText("Identifiant · " + data.id());
                email.setText(Objects.requireNonNullElse(data.email(), "Non renseignée"));
                phone.setText(Objects.requireNonNullElse(data.phone(), "Non renseigné"));
                ProfilePhoto.display(sidebarAvatar, data.name(), data.photo(), 42);
                preview(data.photo());
                if (saving) feedback.setText("Photo mise à jour.");
            }
            setBusy(false);
        }));
    }

    private void setBusy(boolean value) {
        busy = value;
        back.setDisable(value && profile != null);
        choose.setDisable(value || profile == null);
        remove.setDisable(value);
        remove.setVisible(preview != null);
        save.setDisable(value);
        save.setVisible(profile != null && !Objects.equals(preview, profile.photo()));
        retry.setVisible(!value && profile == null);
    }

    private void preview(String photo) {
        preview = photo;
        ProfilePhoto.display(avatar, profile.name(), photo, 116);
        choose.setText(photo == null ? "Choisir une photo" : "Changer la photo");
        feedback.setText("");
        setBusy(busy);
    }

    private void chooseFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Photo de profil");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
                "Images JPEG et PNG", "*.jpg", "*.jpeg", "*.png", "*.JPG", "*.JPEG", "*.PNG"));
        File file = chooser.showOpenDialog(getScene().getWindow());
        if (file != null) loadPhoto(file);
    }

    void loadPhoto(File file) {
        setBusy(true);
        feedback.setText("Préparation de la photo…");
        CompletableFuture.supplyAsync(() -> {
            try {
                return ProfilePhoto.prepare(file);
            } catch (IOException ex) {
                throw new CompletionException(ex);
            }
        }).whenComplete((photo, error) -> Platform.runLater(() -> {
            if (error == null) preview(photo);
            else feedback.setText("Image invalide. Choisissez un JPEG ou PNG de 10 Mo et 40 Mpx maximum.");
            setBusy(false);
        }));
    }
}
