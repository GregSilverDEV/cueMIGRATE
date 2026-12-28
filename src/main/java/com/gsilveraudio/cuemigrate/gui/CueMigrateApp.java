// cueMIGRATE
// Copyright (C) 2026 Greg Silver, GSILVER Audio
// SPDX-License-Identifier: GPL-3.0-only

package com.gsilveraudio.cuemigrate.gui;

import com.gsilveraudio.cuemigrate.Product;

import javafx.application.Application;
import javafx.stage.Stage;

/** JavaFX workspace. The command-line entry remains {@code com.gsilveraudio.cuemigrate.Main}. */
public final class CueMigrateApp extends Application
{
    public static void main(String[] args)
    {
        launch(args);
    }

    @Override
    public void start(Stage stage)
    {
        Assets.load();
        Shell shell = new Shell(stage);
        stage.setTitle(Product.NAME);
        stage.setScene(shell.scene());
        stage.setResizable(false);
        if (Assets.dockIcon != null)
            stage.getIcons().add(Assets.dockIcon);
        else if (Assets.appIcon != null)
            stage.getIcons().add(Assets.appIcon);
        Settings.place(stage);
        stage.xProperty().addListener((obs, previous, value) -> Settings.remember(stage));
        stage.yProperty().addListener((obs, previous, value) -> Settings.remember(stage));
        stage.setOnCloseRequest(event -> shell.remember());
        stage.show();
    }
}
