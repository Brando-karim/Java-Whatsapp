package com.whatsapp.ui;

import com.whatsapp.ui.contact.AddContactDialog;
import com.whatsapp.media.VoiceNote;
import com.whatsapp.ui.chat.MessageBubble;
import com.whatsapp.ui.chat.VoiceControls;
import com.whatsapp.ui.core.ChatMessage;
import com.whatsapp.ui.core.ContactItem;
import com.whatsapp.ui.core.MockChatBackend;
import com.whatsapp.ui.profile.Avatars;
import com.whatsapp.model.ContactInfo;
import com.whatsapp.model.GroupInfo;
import com.whatsapp.model.UserProfile;
import javafx.scene.control.Label;
import javafx.scene.image.ImageView;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import com.whatsapp.ui.group.CreateGroupDialog;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "whatsapp.test.desktop", matches = "true")
class DesktopDialogsTest {
    @BeforeAll
    static void startToolkit() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @AfterAll
    static void stopToolkit() {
        Platform.exit();
    }

    @Test
    void voiceBubblesPreserveGroupSenderAndLeavePlainTextAlone() throws Exception {
        fx(() -> {
            var voice = new VoiceControls();
            var now = java.time.LocalDateTime.now();
            String note = VoiceNote.encode(new short[VoiceNote.RATE]);
            var group = MessageBubble.create(new ChatMessage("group:1", "Alice · " + note, now, false), voice);
            assertEquals("Alice", ((Label) group.lookup(".bubble-text")).getText());
            assertNotNull(group.lookup(".voice-button"));
            var mine = MessageBubble.create(new ChatMessage("bob", note, now, true), voice);
            assertNotNull(mine.lookup(".voice-button"));
            assertNull(mine.lookup(".bubble-text"));
            var text = MessageBubble.create(new ChatMessage("bob", "hello", now, false), voice);
            assertNull(text.lookup(".voice-button"));
            assertEquals("hello", ((Label) text.lookup(".bubble-text")).getText());
        });
    }

    @Test
    void avatarChangesReachAllVisibleCopiesAndRestoreInitials() throws Exception {
        class Backend extends MockChatBackend {
            java.util.function.BiConsumer<Integer, String> listener;
            final List<Integer> watched = new java.util.ArrayList<>();
            @Override public void onAvatarChanged(java.util.function.BiConsumer<Integer, String> value) {
                listener = value;
            }
            @Override public void watchAvatar(int id) { watched.add(id); }
        }
        var backend = new Backend();
        backend.login("Alice", "test");
        var avatars = new Avatars(backend);
        var labels = new java.util.ArrayList<Label>();
        fx(() -> {
            labels.add(avatars.user(2, "Bob", 42));
            labels.add(avatars.user(2, "Bob", 32));
            var group = new GroupInfo(7, "Team", List.of(
                    new ContactInfo(1, "Alice", true), new ContactInfo(4, "Dave", true),
                    new ContactInfo(3, "Carol", true), new ContactInfo(2, "Bob", true)));
            var stack = avatars.group(group);
            labels.add((Label) stack.getChildren().getLast());
            assertEquals(List.of(2, 4, 3), backend.watched);
        });
        backend.listener.accept(2, UserProfile.PREFIX + "A".repeat(4 * UserProfile.SIZE * UserProfile.SIZE));
        fx(() -> labels.forEach(label -> assertInstanceOf(ImageView.class, label.getGraphic())));
        backend.listener.accept(2, null);
        fx(() -> {
            labels.forEach(label -> {
                assertNull(label.getGraphic());
                assertEquals("B", label.getText());
            });
            avatars.dispose();
            assertNull(backend.listener);
        });
    }

    private static void fx(Runnable work) throws Exception {
        CompletableFuture.runAsync(work, Platform::runLater).get(5, TimeUnit.SECONDS);
    }

    @Test
    void searchByNameAndSelectThreeParticipantsWithoutModifiers() throws Exception {
        var contacts = List.of(ContactItem.serverUser(2, "Bob", true),
                ContactItem.serverUser(3, "Carol", false), ContactItem.serverUser(4, "Dave", true));
        var added = new CompletableFuture<ContactItem>();
        var chosen = new CompletableFuture<List<ContactItem>>();
        Platform.runLater(() -> AddContactDialog.show(null,
                CompletableFuture.completedFuture(contacts),
                id -> CompletableFuture.completedFuture(contacts.get(id - 2)), added::complete));
        interact(root -> {
            ((TextField) root.lookup(".text-field")).setText("car");
            var results = (ListView<?>) root.lookup(".list-view");
            assertEquals(List.of(contacts.get(1)), results.getItems());
            results.getSelectionModel().select(0);
            ((Button) root.lookup(".primary-button")).fire();
        });
        assertEquals(contacts.get(1), added.get(5, TimeUnit.SECONDS));
        Platform.runLater(() -> CreateGroupDialog.show(null, contacts,
                (name, members) -> chosen.complete(members)));
        interact(root -> {
            ((TextField) root.lookup(".text-field")).setText("Team");
            root.lookupAll(".check-box").forEach(box -> ((CheckBox) box).fire());
            ((Button) root.lookup(".primary-button")).fire();
        });
        assertEquals(contacts, chosen.get(5, TimeUnit.SECONDS));
    }

    private static void interact(Consumer<Parent> action) throws Exception {
        // Run after the modal stage and its asynchronous directory callback.
        var done = new CompletableFuture<Void>();
        Platform.runLater(() -> Platform.runLater(() -> {
            try {
                action.accept(Window.getWindows().getLast().getScene().getRoot());
                done.complete(null);
            } catch (Throwable failure) {
                done.completeExceptionally(failure);
            }
        }));
        done.get(5, TimeUnit.SECONDS);
    }
}
