// cueMIGRATE
// Copyright (C) 2026 Greg Silver, GSILVER Audio
// SPDX-License-Identifier: GPL-3.0-only

package com.gsilveraudio.cuemigrate.gui;

import java.util.ArrayList;
import java.util.List;

import javafx.collections.ObservableList;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundFill;
import javafx.scene.layout.CornerRadii;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.shape.ArcTo;
import javafx.scene.shape.ClosePath;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;
import javafx.scene.shape.PathElement;

/** Central cueMIGRATE colour roles and panel geometry. */
final class Theme
{
    static final Color BACKGROUND = Color.web("#161819");
    static final Color PANEL = Color.web("#242729");
    static final Color INSET = Color.web("#191C1E");
    static final Color FIELD = Color.web("#323639");
    static final Color LINE = Color.web("#42474B");
    static final Color FAINT = Color.web("#72777B");
    static final Color QUIET = Color.web("#A8ADB1");
    static final Color PAPER = Color.web("#EEEEEE");
    static final Color ACTIVE = Color.web("#494D4F");
    static final Color ACCENT = Color.web("#CF48BF");
    static final Color CONVERTED = Color.web("#5DBF6A");
    static final Color WARNING = Color.web("#D6A24E");
    static final Color FAILED = Color.web("#D46565");
    static final double PANEL_GAP = 9;
    static final double OUTER_RADIUS = 12;
    static final double CONTROL_RADIUS = 4;

    private Theme()
    {
    }

    static void panel(Region region, double topLeft, double topRight, double bottomRight, double bottomLeft)
    {
        region.setBackground(new Background(new BackgroundFill(
            PANEL, new CornerRadii(topLeft, topRight, bottomRight, bottomLeft, false), null)));
        Path clip = new Path();
        clip.setFill(Color.BLACK);
        clip.getElements().setAll(corner(4000, 4000, topLeft, topRight, bottomRight, bottomLeft));
        region.setClip(clip);
        region.layoutBoundsProperty().addListener((obs, previous, bounds) ->
        {
            if (bounds.getWidth() > 1 && bounds.getHeight() > 1)
                clip.getElements().setAll(corner(bounds.getWidth(), bounds.getHeight(), topLeft, topRight,
                    bottomRight, bottomLeft));
        });
    }

    private static List<PathElement> corner(double width, double height, double topLeft, double topRight,
        double bottomRight, double bottomLeft)
    {
        double tl = Math.min(topLeft, Math.min(width, height) / 2);
        double tr = Math.min(topRight, Math.min(width, height) / 2);
        double br = Math.min(bottomRight, Math.min(width, height) / 2);
        double bl = Math.min(bottomLeft, Math.min(width, height) / 2);
        List<PathElement> elements = new ArrayList<>();
        elements.add(new MoveTo(tl, 0));
        elements.add(new LineTo(width - tr, 0));
        arc(elements, tr, width, tr);
        elements.add(new LineTo(width, height - br));
        arc(elements, br, width - br, height);
        elements.add(new LineTo(bl, height));
        arc(elements, bl, 0, height - bl);
        elements.add(new LineTo(0, tl));
        arc(elements, tl, tl, 0);
        elements.add(new ClosePath());
        return elements;
    }

    private static void arc(List<PathElement> elements, double radius, double x, double y)
    {
        if (radius <= 0)
            elements.add(new LineTo(x, y));
        else
        {
            ArcTo arc = new ArcTo();
            arc.setRadiusX(radius);
            arc.setRadiusY(radius);
            arc.setX(x);
            arc.setY(y);
            arc.setSweepFlag(true);
            elements.add(arc);
        }
    }
}
