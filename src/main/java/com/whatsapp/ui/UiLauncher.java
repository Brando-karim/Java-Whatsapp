package com.whatsapp.ui;

import javafx.application.Application;

/**
 * Launcher with a main() that does NOT extend Application.
 * Avoids the "JavaFX runtime components are missing" error when run from IntelliJ.
 * Run this class with the green arrow.
 */
public class UiLauncher {

    public static void main(String[] args) {
        Application.launch(UiApp.class, args);
    }
}
