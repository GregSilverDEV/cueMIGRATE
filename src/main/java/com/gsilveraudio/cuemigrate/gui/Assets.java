// cueMIGRATE
// Copyright (C) 2026 Greg Silver, GSILVER Audio
// SPDX-License-Identifier: GPL-3.0-only

package com.gsilveraudio.cuemigrate.gui;

import java.io.InputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.paint.Color;
import javafx.scene.shape.SVGPath;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.transform.Scale;
import javafx.scene.transform.Translate;

/** Embedded Inter, the cueMIGRATE wordmark and icon, and the supplied line icons. */
final class Assets
{
    private static final Pattern PATH = Pattern.compile("<path\\b([^>]*)>", Pattern.CASE_INSENSITIVE);
    private static final Pattern ATTR = Pattern.compile("\\b(id|d)\\s*=\\s*\"([^\"]*)\"");

    static String family = "Inter";
    static Image wordmark;
    static Image appIcon;
    static Image dockIcon;

    private Assets()
    {
    }

    static void load()
    {
        Font regular = loadFont("/gui/Inter-Regular.ttf");
        loadFont("/gui/Inter-Medium.ttf");
        loadFont("/gui/Inter-SemiBold.ttf");
        if (regular != null)
            family = regular.getFamily();
        wordmark = image("/gui/wordmark.png");
        appIcon = image("/gui/app-icon.png");
        dockIcon = image("/gui/dock-icon.png");
    }

    static Font font(FontWeight weight, double size)
    {
        return Font.font(family, weight, size);
    }

    /**
     * Header lockup. The visible symbol matches the wordmark height, with 8 pixels between them.
     */
    static Node lockup()
    {
        Node symbol = symbolMark();
        javafx.scene.layout.HBox row = new javafx.scene.layout.HBox(8);
        row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        row.setMinHeight(33);
        row.setPrefHeight(33);
        row.setMaxHeight(33);
        row.getChildren().add(symbol);
        ImageView word = fitted(wordmark, 22.5);
        if (word != null)
        {
            word.setSmooth(true);
            row.getChildren().add(word);
        }
        return row;
    }

    static ImageView wordmarkView(double height)
    {
        return fitted(wordmark, height);
    }

    static ImageView appIconView(double size)
    {
        ImageView view = fitted(appIcon, size);
        if (view != null)
        {
            view.setFitWidth(size);
            view.setFitHeight(size);
        }
        return view;
    }

    /** Line icon from a supplied SVG, tinted. The graphic is sized to {@code box}. */
    static Node icon(String resource, Color color, double box)
    {
        return paths(resource, color, box, false);
    }

    /** Arrow from the app-icon artwork, without the tile. */
    static Node mark(Color color, double box)
    {
        return paths("/gui/cueMIGRATE-App-Icon.svg", color, box, true);
    }

    /**
     * Visible symbol height is 16. The cueDRUM symbol box is 512 units, the glyph is 243 tall
     * and starts 134.5 units from the left. Those figures place the ink, not the SVG canvas.
     */
    private static Node symbolMark()
    {
        Group shapes = pathGroup("/gui/cueMIGRATE-App-Icon.svg", Theme.ACCENT, true);
        if (shapes.getChildren().isEmpty())
            return shapes;
        // Tight ink box of the supplied symbol, drawn 16 pixels high.
        var bounds = shapes.getBoundsInLocal();
        final double visible = 22.5;
        double scale = visible / bounds.getHeight();
        shapes.getTransforms().add(new Scale(scale, scale, 0, 0));
        shapes.setTranslateX(-bounds.getMinX() * scale);
        shapes.setTranslateY(-bounds.getMinY() * scale);
        shapes.setMouseTransparent(true);
        shapes.setManaged(false);
        double width = bounds.getWidth() * scale;
        javafx.scene.layout.Pane frame = new javafx.scene.layout.Pane(shapes);
        frame.setMinSize(width, visible);
        frame.setPrefSize(width, visible);
        frame.setMaxSize(width, visible);
        frame.setMouseTransparent(true);
        return frame;
    }

    private static Group pathGroup(String resource, Color color, boolean symbolOnly)
    {
        Group shapes = new Group();
        String svg = text(resource);
        if (svg == null)
            return shapes;
        boolean strokeIcon = !symbolOnly && svg.contains("icon-tabler");
        Matcher matcher = PATH.matcher(svg);
        while (matcher.find())
        {
            String attrs = matcher.group(1);
            String id = "";
            String data = "";
            Matcher attr = ATTR.matcher(attrs);
            while (attr.find())
            {
                if ("id".equalsIgnoreCase(attr.group(1)))
                    id = attr.group(2);
                else if ("d".equalsIgnoreCase(attr.group(1)))
                    data = attr.group(2);
            }
            if (data.isEmpty() || attrs.contains("stroke=\"none\""))
                continue;
            if (symbolOnly && !id.startsWith("upper-input") && !id.startsWith("lower-input")
                && !id.startsWith("center-input"))
                continue;
            if (!symbolOnly && "background".equals(id))
                continue;
            SVGPath path = new SVGPath();
            path.setContent(data);
            if (strokeIcon)
            {
                path.setFill(Color.TRANSPARENT);
                path.setStroke(color);
                path.setStrokeWidth(2);
                path.setStrokeLineCap(StrokeLineCap.ROUND);
                path.setStrokeLineJoin(StrokeLineJoin.ROUND);
            }
            else
                path.setFill(color);
            shapes.getChildren().add(path);
        }
        return shapes;
    }

    private static Node paths(String resource, Color color, double box, boolean symbolOnly)
    {
        Group shapes = pathGroup(resource, color, symbolOnly);
        if (shapes.getChildren().isEmpty())
            return shapes;
        var bounds = shapes.getBoundsInLocal();
        double scale = box / Math.max(bounds.getHeight(), 1);
        shapes.getTransforms().add(new Translate(-bounds.getMinX(), -bounds.getMinY()));
        shapes.getTransforms().add(new Scale(scale, scale, 0, 0));
        Group fitted = new Group(shapes);
        fitted.setMouseTransparent(true);
        return fitted;
    }

    private static ImageView fitted(Image image, double height)
    {
        if (image == null)
            return new ImageView();
        ImageView view = new ImageView(image);
        view.setFitHeight(height);
        view.setPreserveRatio(true);
        view.setSmooth(true);
        return view;
    }

    private static Font loadFont(String resource)
    {
        try (InputStream in = Assets.class.getResourceAsStream(resource))
        {
            if (in == null)
                return null;
            return Font.loadFont(in, 13);
        }
        catch (Exception ex)
        {
            return null;
        }
    }

    private static Image image(String resource)
    {
        var url = Assets.class.getResource(resource);
        return url == null ? null : new Image(url.toExternalForm(), true);
    }

    private static String text(String resource)
    {
        try (InputStream in = Assets.class.getResourceAsStream(resource))
        {
            if (in == null)
                return null;
            return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        catch (Exception ex)
        {
            return null;
        }
    }

}
