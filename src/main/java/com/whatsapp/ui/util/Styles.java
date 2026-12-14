package com.whatsapp.ui.util;

import javafx.scene.Scene;

import java.net.URL;

public final class Styles {

    private Styles() {
    }

    /** Applies the shared stylesheet (resources/css/style.css) to a scene. */
    public static void apply(Scene scene) {
        URL url = Styles.class.getResource("/css/style.css");
        if (url != null) {
            scene.getStylesheets().add(url.toExternalForm());
        }
    }
}
