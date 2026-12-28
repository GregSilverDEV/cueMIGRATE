// cueMIGRATE
// Copyright (C) 2026 Greg Silver, GSILVER Audio
// SPDX-License-Identifier: GPL-3.0-only

package com.gsilveraudio.cuemigrate.gui;

import java.awt.Desktop;
import java.net.URI;

import com.gsilveraudio.cuemigrate.Product;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.FontWeight;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;

/** About, report and detail cards in the same surface language. */
final class Cards
{
    private Cards()
    {
    }

    static void about(Window owner)
    {
        VBox body = new VBox(8);
        body.setAlignment(Pos.TOP_CENTER);
        body.setPadding(new Insets(28, 28, 22, 28));
        body.setFillWidth(true);
        var icon = Assets.appIconView(72);
        if (icon != null)
            body.getChildren().add(icon);
        Label title = Bits.text(Product.NAME, "panel-title", FontWeight.MEDIUM, 22);
        Label version = Bits.text("Version " + Product.VERSION, "about-version", FontWeight.NORMAL, 13);
        Label by = Bits.text("by GSILVER Audio", "about-name", FontWeight.MEDIUM, 14);
        Label tag = Bits.text("Free & Open Source Kit Converter", "about-people", FontWeight.NORMAL, 13);
        body.getChildren().addAll(title, version, by, tag, rule(), kicker("BUILT ON OPEN-SOURCE TECHNOLOGY"));
        credit(body, "ConvertWithMoss", "Jürgen Moßgraber");
        credit(body, "NITools", "Joan Roig · Moai Beats");
        credit(body, "SitalaConverter", "Scott Wheeler · Decomposer");
        credit(body, "OpenJFX", "GNU GPL v2 with the Classpath Exception");
        credit(body, "Tabler Icons", "Paweł Kuna · MIT License");
        credit(body, "Inter", "Rasmus Andersson · SIL Open Font License 1.1");
        body.getChildren().add(rule());
        body.getChildren().add(Bits.text("Licensed under GPL-3.0-only", "about-name", FontWeight.MEDIUM, 13));
        body.getChildren().add(Bits.text("© 2026 GSILVER Audio and respective contributors", "about-people", FontWeight.NORMAL, 12));
        StackPane licenses = Bits.tool("Source Code & Licenses", null, () -> browse(Product.SOURCE));
        licenses.setMaxWidth(Double.MAX_VALUE);
        VBox.setMargin(licenses, new Insets(12, 0, 0, 0));
        body.getChildren().add(licenses);
        show(owner, body, 420);
    }

    static void text(Window owner, String heading, String content)
    {
        Label title = Bits.text(heading, "panel-title", FontWeight.MEDIUM, 15);
        TextArea area = new TextArea(content == null ? "" : content);
        area.setEditable(false);
        area.setWrapText(true);
        area.setFont(Assets.font(FontWeight.NORMAL, 12));
        area.setPrefSize(520, 360);
        VBox.setVgrow(area, Priority.ALWAYS);
        VBox body = new VBox(12, title, area);
        body.setPadding(new Insets(22, 22, 22, 22));
        show(owner, body, 580);
    }

    static void browse(String url)
    {
        try
        {
            if (Desktop.isDesktopSupported())
                Desktop.getDesktop().browse(URI.create(url));
        }
        catch (Exception ex)
        {
            // The address remains visible in the control that opened it.
        }
    }

    static void openFolder(java.nio.file.Path directory)
    {
        try
        {
            if (Desktop.isDesktopSupported())
                Desktop.getDesktop().open(directory.toFile());
        }
        catch (Exception ex)
        {
            // The caller keeps the path on screen.
        }
    }

    private static void credit(VBox body, String name, String people)
    {
        VBox block = new VBox(2, Bits.text(name, "about-name", FontWeight.MEDIUM, 14),
            Bits.text(people, "about-people", FontWeight.NORMAL, 12));
        block.setAlignment(Pos.CENTER);
        VBox.setMargin(block, new Insets(8, 0, 0, 0));
        body.getChildren().add(block);
    }

    private static Label kicker(String value)
    {
        Label label = Bits.text(value, "about-kicker", FontWeight.MEDIUM, 11);
        VBox.setMargin(label, new Insets(8, 0, 0, 0));
        return label;
    }

    private static Region rule()
    {
        Region rule = new Region();
        rule.setMinHeight(1);
        rule.setPrefHeight(1);
        rule.setMaxHeight(1);
        rule.setBackground(new javafx.scene.layout.Background(
            new javafx.scene.layout.BackgroundFill(Theme.LINE, null, null)));
        VBox.setMargin(rule, new Insets(10, 0, 4, 0));
        return rule;
    }

    private static void show(Window owner, VBox body, double width)
    {
        StackPane close = new StackPane(new Label("×"));
        close.setMinSize(27, 27);
        close.setPrefSize(27, 27);
        Label mark = (Label) close.getChildren().get(0);
        mark.setFont(Assets.font(FontWeight.NORMAL, 16));
        mark.setTextFill(Theme.QUIET);
        close.setOnMouseEntered(event -> close.setStyle("-fx-background-color: #323639; -fx-background-radius: 4;"));
        close.setOnMouseExited(event -> close.setStyle("-fx-background-color: transparent;"));
        BorderPane frame = new BorderPane();
        HBox top = new HBox(close);
        top.setAlignment(Pos.CENTER_RIGHT);
        top.setPadding(new Insets(8, 8, 0, 8));
        frame.setTop(top);
        frame.setCenter(body);
        Theme.panel(frame, 12, 12, 12, 12);
        frame.setPrefWidth(width);
        Scene scene = new Scene(frame);
        scene.setFill(Color.TRANSPARENT);
        scene.getStylesheets().add(Cards.class.getResource("/gui/cuemigrate.css").toExternalForm());
        Stage stage = new Stage(StageStyle.TRANSPARENT);
        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setResizable(false);
        stage.setScene(scene);
        close.setOnMouseClicked(event -> stage.close());
        scene.setOnKeyPressed(event ->
        {
            if (event.getCode() == KeyCode.ESCAPE)
                stage.close();
        });
        stage.setOnShown(event -> stage.requestFocus());
        stage.sizeToScene();
        stage.centerOnScreen();
        if (owner != null)
        {
            stage.setX(owner.getX() + (owner.getWidth() - width) / 2);
            stage.setY(owner.getY() + 48);
        }
        stage.show();
    }
}
