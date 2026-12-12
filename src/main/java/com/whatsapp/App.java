
package com.whatsapp;

import javafx.application.Application;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import com.whatsapp.DAO.CreationTables;

public class App extends Application {

    @Override
    public void start(Stage stage) {

        Label label = new Label("WhatsApp Desktop");

        Scene scene = new Scene(label, 500, 300);

        stage.setTitle("WhatsApp Desktop");
        stage.setScene(scene);
        stage.show();
    }

    public static void main(String[] args) {
        // Créer les tables si elles n'existent pas
        CreationTables.creerTables();
        launch(args);
    }
}
