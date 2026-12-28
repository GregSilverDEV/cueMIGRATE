// cueMIGRATE
// Copyright (C) 2026 Greg Silver, GSILVER Audio
// SPDX-License-Identifier: GPL-3.0-only

package com.gsilveraudio.cuemigrate.gui;

import java.util.prefs.Preferences;

import com.gsilveraudio.cuemigrate.Product;

import javafx.geometry.Rectangle2D;
import javafx.stage.Screen;
import javafx.stage.Stage;

/** Last output directory and window position. */
final class Settings
{
    private static final Preferences PREFS = Preferences.userRoot().node(Product.PREFERENCES_NODE);

    private Settings()
    {
    }

    static String output()
    {
        return PREFS.get("output", "");
    }

    static void output(String path)
    {
        PREFS.put("output", path == null ? "" : path);
    }

    static void place(Stage stage)
    {
        double x = PREFS.getDouble("x", Double.NaN);
        double y = PREFS.getDouble("y", Double.NaN);
        if (Double.isNaN(x) || Double.isNaN(y) || !onScreen(x, y))
        {
            stage.centerOnScreen();
            return;
        }
        stage.setX(x);
        stage.setY(y);
    }

    static void remember(Stage stage)
    {
        if (Double.isNaN(stage.getX()) || Double.isNaN(stage.getY()))
            return;
        PREFS.putDouble("x", stage.getX());
        PREFS.putDouble("y", stage.getY());
    }

    private static boolean onScreen(double x, double y)
    {
        for (Screen screen : Screen.getScreens())
        {
            Rectangle2D bounds = screen.getVisualBounds();
            if (bounds.contains(x + 40, y + 20))
                return true;
        }
        return false;
    }
}
