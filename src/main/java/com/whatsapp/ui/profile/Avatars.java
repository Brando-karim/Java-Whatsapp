package com.whatsapp.ui.profile;

import com.whatsapp.model.GroupInfo;
import com.whatsapp.ui.core.ChatBackend;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.layout.HBox;

import java.util.HashMap;
import java.util.Map;

/** One decoded image and one subscription per visible account per login. */
public final class Avatars {
    private final ChatBackend backend;
    private final Map<Integer, ObjectProperty<Image>> images = new HashMap<>();

    public Avatars(ChatBackend backend) {
        this.backend = backend;
        backend.onAvatarChanged((id, photo) -> Platform.runLater(() -> {
            var image = images.get(id);
            if (image != null) image.set(photo == null ? null : ProfilePhoto.image(photo));
        }));
    }

    public void dispose() {
        backend.onAvatarChanged(null);
        images.clear();
    }

    public Label user(Integer id, String name, int size) {
        String initial = name.substring(0, name.offsetByCodePoints(0, 1)).toUpperCase();
        Label label = new Label(initial);
        label.setAccessibleText(name);
        label.getStyleClass().addAll("contact-avatar", "tone-" + Math.floorMod(name.hashCode(), 4));
        if (size < 42) label.getStyleClass().add("small-avatar");
        label.setMinSize(size, size);
        label.setMaxSize(size, size);
        if (id != null) {
            ObjectProperty<Image> photo = images.computeIfAbsent(id, key -> {
                backend.watchAvatar(key);
                return new SimpleObjectProperty<>();
            });
            label.textProperty().bind(Bindings.when(photo.isNull()).then(initial).otherwise(""));
            label.graphicProperty().bind(photo.map(image -> ProfilePhoto.round(image, size)));
        }
        return label;
    }

    public HBox group(GroupInfo group) {
        HBox stack = new HBox(-9);
        stack.setAlignment(Pos.CENTER_LEFT);
        stack.getStyleClass().add("member-stack");
        var me = backend.getAuthenticatedUser();
        group.members().stream()
                .filter(member -> me == null || member.id() != me.id())
                .limit(3).forEach(member -> {
                    Label avatar = user(member.id(), member.displayName(), 30);
                    avatar.setTooltip(new Tooltip(member.displayName()));
                    stack.getChildren().add(avatar);
                });
        return stack;
    }
}
