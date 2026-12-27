package com.whatsapp.ui.util;

import javafx.scene.SnapshotParameters;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundImage;
import javafx.scene.layout.BackgroundPosition;
import javafx.scene.layout.BackgroundRepeat;
import javafx.scene.layout.BackgroundSize;
import javafx.scene.paint.Color;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.SVGPath;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;

/** Small, scalable line icons shared by the desktop screens. */
public final class Icons {
    private Icons() {}

    public static final String CONTACT = "M12 7a4 4 0 1 1 -8 0a4 4 0 1 1 8 0 M1 20v-1q0-5 7-5t7 5v1 M16 9h7 M19.5 5.5v7";
    public static final String GROUP = "M12 7a4 4 0 1 1 -8 0a4 4 0 1 1 8 0 M1 20v-1q0-5 7-5t7 5v1 M16 3q6 4 0 8 M18 14q4 1 4 6";
    public static final String PHONE = "M3 3h5l2 5-3 2q2 5 7 7l2-3 5 2v5C11 23 1 13 3 3Z";
    public static final String VIDEO = "M4 5h10q2 0 2 2v10q0 2-2 2H4q-2 0-2-2V7q0-2 2-2Z M16 10l6-4v12l-6-4";
    public static final String EXIT = "M10 3H4v18h6 M9 12h13 M17 7l5 5-5 5";
    public static final String SEND = "M2 3l20 9-20 9 3-9Z M5 12h15";
    private static final String CHAT = "M6 17L2 21l1-7Q0 2 12 2Q23 2 22 11Q21 21 6 17Z M8 10h.2 M12 10h.2 M16 10h.2";

    public static SVGPath line(String path) {
        SVGPath icon = new SVGPath();
        icon.setContent(path);
        icon.setFill(null);
        icon.setStrokeWidth(1.8);
        icon.setStrokeLineJoin(StrokeLineJoin.ROUND);
        icon.setStrokeLineCap(StrokeLineCap.ROUND);
        icon.getStyleClass().add("line-icon");
        return icon;
    }

    public static void decorate(Button button, String path, String description) {
        button.setGraphic(line(path));
        button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        button.setAccessibleText(description);
        button.setTooltip(new Tooltip(description));
    }

    /** Render a small transparent tile once, independently of the scrolling messages. */
    public static Background wallpaper() {
        Canvas tile = new Canvas(240, 192);
        var pen = tile.getGraphicsContext2D();
        pen.setStroke(Color.web("#287F68", 0.09));
        pen.setLineWidth(1.5);
        pen.setLineJoin(StrokeLineJoin.ROUND);
        pen.setLineCap(StrokeLineCap.ROUND);
        String star = "M12 1Q13 11 22 12Q13 13 12 23Q11 13 2 12Q11 11 12 1Z";
        String heart = "M12 21Q-3 11 3 5Q7 1 12 7Q17 1 21 5Q27 11 12 21Z";
        String[] shapes = {CHAT, star, SEND, heart, PHONE, star};
        for (int i = 0; i < shapes.length; i++) {
            pen.save();
            pen.translate(20 + (i % 3) * 80 + (i / 3) * 37, 32 + (i / 3) * 96);
            pen.rotate(i % 2 == 0 ? -20 : 15);
            double scale = star.equals(shapes[i]) ? 0.5 : 0.85;
            pen.scale(scale, scale);
            pen.translate(-12, -12);
            pen.beginPath();
            pen.appendSVGPath(shapes[i]);
            pen.stroke();
            pen.restore();
        }
        pen.setFill(Color.web("#287F68", 0.12));
        for (int i = 0; i < 5; i++) {
            pen.fillOval(16 + 48 * i, 74 + (i % 2) * 10, 3, 3);
            pen.fillOval(35 + 48 * i, 163 + (i % 3) * 8, 3, 3);
        }
        SnapshotParameters parameters = new SnapshotParameters();
        parameters.setFill(Color.TRANSPARENT);
        return new Background(new BackgroundImage(tile.snapshot(parameters, null),
                BackgroundRepeat.REPEAT, BackgroundRepeat.REPEAT,
                BackgroundPosition.DEFAULT, BackgroundSize.DEFAULT));
    }

    public static StackPane brand() {
        SVGPath chat = line(CHAT);
        chat.setScaleX(1.4);
        chat.setScaleY(1.4);
        StackPane mark = new StackPane(chat);
        mark.getStyleClass().add("brand-mark");
        return mark;
    }
}
