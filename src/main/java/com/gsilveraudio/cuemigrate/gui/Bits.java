// cueMIGRATE
// Copyright (C) 2026 Greg Silver, GSILVER Audio
// SPDX-License-Identifier: GPL-3.0-only

package com.gsilveraudio.cuemigrate.gui;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.FontWeight;

/** Toolbar buttons and segment groups. No default JavaFX chrome. */
final class Bits
{
    private static boolean keyboard;

    private Bits()
    {
    }

    static StackPane tool(String text, String icon, Runnable action)
    {
        return button("tool", text, icon, Theme.PAPER, action);
    }

    static StackPane accent(String text, Runnable action)
    {
        return button("accent", text, null, Theme.PAPER, action);
    }

    static StackPane iconButton(String icon, boolean main, Runnable action)
    {
        StackPane pane = new StackPane(Bits.icon(icon, Theme.PAPER, 12));
        pane.getStyleClass().add("icon-button");
        if (main)
            pane.getStyleClass().add("main");
        pane.setFocusTraversable(true);
        wire(pane, action);
        pane.disabledProperty().addListener((obs, was, disabled) -> tint(pane, disabled ? Theme.FAINT : Theme.PAPER));
        return pane;
    }

    /** Header menu control: 33 pixels, 11-pixel quiet icon, field at rest. */
    static StackPane menuButton(String icon, Runnable action)
    {
        StackPane pane = new StackPane(Bits.icon(icon, Theme.QUIET, 11));
        pane.getStyleClass().add("menu-button");
        pane.setFocusTraversable(true);
        wire(pane, action);
        pane.setOnMouseEntered(event -> tint(pane, Theme.PAPER));
        pane.setOnMouseExited(event -> tint(pane, pane.isDisabled() ? Theme.FAINT : Theme.QUIET));
        pane.setOnMousePressed(event -> tint(pane, Theme.PAPER));
        pane.setOnMouseReleased(event -> tint(pane, pane.isHover() ? Theme.PAPER : Theme.QUIET));
        pane.disabledProperty().addListener((obs, was, disabled) -> tint(pane, disabled ? Theme.FAINT : Theme.QUIET));
        return pane;
    }

    static void trackKeyboardFocus(javafx.scene.Scene scene)
    {
        scene.addEventFilter(KeyEvent.KEY_PRESSED, event ->
        {
            if (event.getCode() == KeyCode.TAB)
                keyboard = true;
        });
        scene.addEventFilter(MouseEvent.ANY, event -> keyboard = false);
        scene.focusOwnerProperty().addListener((obs, previous, next) ->
        {
            if (previous != null)
                previous.getStyleClass().remove("key-focus");
            if (next != null && keyboard)
                next.getStyleClass().add("key-focus");
        });
    }

    static HBox segments(StackPane... parts)
    {
        HBox bar = new HBox(1);
        bar.getStyleClass().add("segment-bar");
        bar.setAlignment(Pos.CENTER_LEFT);
        for (StackPane part : parts)
        {
            part.getStyleClass().remove("tool");
            part.getStyleClass().add("segment");
            bar.getChildren().add(part);
        }
        Rectangle clip = new Rectangle();
        clip.setArcWidth(Theme.CONTROL_RADIUS * 2);
        clip.setArcHeight(Theme.CONTROL_RADIUS * 2);
        clip.widthProperty().bind(bar.widthProperty());
        clip.heightProperty().bind(bar.heightProperty());
        bar.setClip(clip);
        bar.setMinHeight(27);
        bar.setPrefHeight(27);
        return bar;
    }

    static Label text(String value, String style, FontWeight weight, double size)
    {
        Label label = new Label(value);
        label.getStyleClass().add(style);
        label.setFont(Assets.font(weight, size));
        return label;
    }

    private static StackPane button(String style, String text, String icon, Color color, Runnable action)
    {
        HBox row = new HBox(5);
        row.setAlignment(Pos.CENTER);
        row.setMouseTransparent(true);
        if (icon != null)
            row.getChildren().add(Bits.icon(icon, color, 12));
        if (text != null && !text.isEmpty())
        {
            Label label = new Label(text);
            label.setFont(Assets.font(FontWeight.MEDIUM, 12));
            row.getChildren().add(label);
        }
        StackPane pane = new StackPane(row);
        pane.getStyleClass().add(style);
        pane.setFocusTraversable(true);
        wire(pane, action);
        pane.disabledProperty().addListener((obs, was, disabled) -> tint(pane, disabled ? Theme.FAINT : color));
        return pane;
    }

    static Node icon(String resource, Color color, double box)
    {
        Node node = Assets.icon(resource, color, box);
        StackPane holder = new StackPane(node);
        holder.setMinSize(box, box);
        holder.setPrefSize(box, box);
        holder.setMaxSize(box, box);
        holder.setMouseTransparent(true);
        holder.getStyleClass().add("glyph");
        return holder;
    }

    private static void tint(StackPane pane, Color color)
    {
        pane.lookupAll(".glyph").forEach(node ->
        {
            if (node instanceof StackPane holder && !holder.getChildren().isEmpty())
            {
                Node graphic = holder.getChildren().get(0);
                if (graphic instanceof javafx.scene.Group group)
                    group.getChildren().forEach(child ->
                    {
                        if (child instanceof javafx.scene.shape.SVGPath path)
                            paint(path, color);
                        if (child instanceof javafx.scene.Group nested)
                            nested.getChildren().forEach(inner ->
                            {
                                if (inner instanceof javafx.scene.shape.SVGPath path)
                                    paint(path, color);
                            });
                    });
            }
        });
    }

    private static void paint(javafx.scene.shape.SVGPath path, Color color)
    {
        if (path.getStroke() != null)
            path.setStroke(color);
        else
            path.setFill(color);
    }

    private static void wire(Region pane, Runnable action)
    {
        pane.setOnMouseClicked(event ->
        {
            if (event.getButton() == MouseButton.PRIMARY && !pane.isDisabled())
                action.run();
        });
        pane.setOnKeyPressed(event ->
        {
            if ((event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.SPACE) && !pane.isDisabled())
            {
                action.run();
                event.consume();
            }
        });
    }
}
