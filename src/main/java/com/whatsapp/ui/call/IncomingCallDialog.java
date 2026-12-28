package com.whatsapp.ui.call;

import com.whatsapp.ui.util.Styles;

import com.whatsapp.call.CallType;
import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;

import java.util.Optional;

/** Popup "X vous appelle" avec Accepter / Refuser. */
public class IncomingCallDialog {
    private final Alert alert;
    private final ButtonType acceptButton = new ButtonType("Accepter", ButtonBar.ButtonData.OK_DONE);
    private final ButtonType rejectButton = new ButtonType("Refuser", ButtonBar.ButtonData.CANCEL_CLOSE);
    private volatile boolean dismissed;

    public IncomingCallDialog(String caller, CallType type) {
        this(caller, type, null);
    }

    public IncomingCallDialog(String caller, CallType type, String groupName) {
        alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setTitle("LOQUI - Appel entrant");
        alert.setHeaderText(groupName == null
                ? caller + " vous appelle"
                : caller + " vous invite à appeler le groupe « " + groupName + " »");
        String callType = type == CallType.VIDEO ? "Appel vidéo" : "Appel audio";
        alert.setContentText(groupName == null
                ? callType
                : callType + " de groupe");
        alert.getButtonTypes().setAll(acceptButton, rejectButton);
        Styles.apply(alert.getDialogPane().getScene());
        alert.getDialogPane().lookupButton(acceptButton).getStyleClass().add("primary-button");
        alert.getDialogPane().lookupButton(rejectButton).getStyleClass().add("end-call");
    }

    /** Affiche la popup. Peut etre appele depuis n'importe quel thread. */
    public void show(Runnable onAccept, Runnable onReject) {
        Platform.runLater(() -> {
            if (dismissed) {
                return;
            }
            Optional<ButtonType> result = alert.showAndWait();
            if (dismissed) {
                return;
            }
            if (result.isPresent() && result.get() == acceptButton) {
                onAccept.run();
            } else {
                onReject.run();
            }
        });
    }

    /** Ferme la popup sans declencher Accepter/Refuser (ex. l'appelant a raccroche). */
    public void dismiss() {
        dismissed = true;
        Platform.runLater(alert::close);
    }
}
