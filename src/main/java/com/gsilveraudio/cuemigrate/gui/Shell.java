// cueMIGRATE
// Copyright (C) 2026 Greg Silver, GSILVER Audio
// SPDX-License-Identifier: GPL-3.0-only

package com.gsilveraudio.cuemigrate.gui;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import com.gsilveraudio.cuemigrate.GuiBatch;
import com.gsilveraudio.cuemigrate.Product;
import com.gsilveraudio.cuemigrate.SourceScan;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.Border;
import javafx.scene.layout.BorderStroke;
import javafx.scene.layout.BorderStrokeStyle;
import javafx.scene.layout.BorderWidths;
import javafx.scene.layout.CornerRadii;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.text.FontWeight;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.stage.Window;

/** The single cueMIGRATE workspace. */
final class Shell
{
    private static final Border DASHED = new Border(new BorderStroke(Theme.LINE, BorderStrokeStyle.DASHED,
        new CornerRadii(4), new BorderWidths(1)));
    private static final Border HOT = new Border(new BorderStroke(Theme.ACCENT, BorderStrokeStyle.SOLID,
        new CornerRadii(4), new BorderWidths(1)));

    private final Stage stage;
    private final ExecutorService work = Executors.newSingleThreadExecutor(task ->
    {
        Thread thread = new Thread(task, Product.CLI);
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicBoolean busy = new AtomicBoolean();
    private final ObservableList<KitRow> rows = FXCollections.observableArrayList();
    private final Set<Path> seen = new HashSet<>();
    private final StringProperty output = new SimpleStringProperty(Settings.output());
    private final StringProperty state = new SimpleStringProperty("Add kits to convert");
    private final StringProperty summary = new SimpleStringProperty("");
    private final StringProperty count = new SimpleStringProperty("0 / 0");
    private final StringProperty kits = new SimpleStringProperty("0 kits");
    private Path report;
    private StackPane addFiles;
    private StackPane addFolder;
    private StackPane chooseOutput;
    private StackPane clearSelected;
    private StackPane clearAll;
    private StackPane viewReport;
    private StackPane openOutput;
    private StackPane convert;
    private VBox drop;
    private ProgressBar progress;
    private TableView<KitRow> table;
    private int done;
    private int converted;
    private int warnings;
    private int failed;
    private int skipped;
    private int notConvertible;

    Shell(Stage stage)
    {
        this.stage = stage;
    }

    Scene scene()
    {
        VBox root = new VBox(9);
        root.setPadding(new Insets(8, 16, 16, 16));
        root.setBackground(new javafx.scene.layout.Background(
            new javafx.scene.layout.BackgroundFill(Theme.BACKGROUND, null, null)));
        VBox panels = new VBox(Theme.PANEL_GAP);
        VBox.setVgrow(panels, Priority.ALWAYS);
        VBox source = sourcePanel();
        VBox queue = queuePanel();
        VBox footer = footerPanel();
        VBox.setVgrow(queue, Priority.ALWAYS);
        panels.getChildren().addAll(source, queue, footer);
        root.getChildren().addAll(header(), panels);
        Scene scene = new Scene(root, 992, 668);
        scene.setFill(Theme.BACKGROUND);
        scene.getStylesheets().add(Shell.class.getResource("/gui/cuemigrate.css").toExternalForm());
        Bits.trackKeyboardFocus(scene);
        root.setFocusTraversable(true);
        root.requestFocus();
        refreshActions();
        return scene;
    }

    private HBox header()
    {
        HBox left = new HBox(Assets.lockup());
        left.setAlignment(Pos.CENTER_LEFT);
        HBox right = new HBox(18);
        right.setAlignment(Pos.CENTER_RIGHT);
        Label vendor = new Label("GSILVER Audio");
        vendor.setFont(Assets.font(FontWeight.MEDIUM, 16));
        vendor.setStyle("-fx-text-fill: #94999C; -fx-background-color: transparent; -fx-padding: 0; -fx-border-width: 0;");
        vendor.setCursor(javafx.scene.Cursor.HAND);
        vendor.setOnMouseClicked(event ->
        {
            if (event.getButton() == javafx.scene.input.MouseButton.PRIMARY)
                Cards.browse("https://gsilveraudio.com");
        });
        right.getChildren().add(vendor);
        StackPane[] menu = new StackPane[1];
        menu[0] = Bits.menuButton("/gui/menu-2.svg", () -> openMenu(menu[0]));
        right.getChildren().add(menu[0]);
        HBox bar = new HBox(left, right);
        HBox.setHgrow(left, Priority.ALWAYS);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setMinHeight(33);
        bar.setPrefHeight(33);
        bar.setMaxHeight(33);
        return bar;
    }

    private void openMenu(StackPane anchor)
    {
        ContextMenu menu = new ContextMenu();
        menu.getItems().addAll(
            item("GSILVER Audio Website", () -> Cards.browse("https://gsilveraudio.com")),
            item("About " + Product.NAME, () -> Cards.about(stage)));
        menu.show(anchor, Side.BOTTOM, 0, 6);
    }

    private static MenuItem item(String title, Runnable action)
    {
        MenuItem item = new MenuItem(title);
        item.setOnAction(event -> action.run());
        return item;
    }

    private VBox sourcePanel()
    {
        drop = new VBox(8);
        drop.setAlignment(Pos.CENTER);
        drop.setMinHeight(128);
        drop.setPrefHeight(132);
        drop.setBorder(DASHED);
        drop.setBackground(new javafx.scene.layout.Background(
            new javafx.scene.layout.BackgroundFill(Theme.INSET, new CornerRadii(4), null)));
        StackPane glyph = new StackPane(Assets.icon("/gui/folder-plus.svg", Theme.ACCENT, 26));
        glyph.setMinSize(28, 28);
        Label title = Bits.text("Drop your kits or folders here", "drop-title", FontWeight.MEDIUM, 16);
        Label formats = Bits.text("Battery · Maschine · Ableton Live · EXS24 · Akai MPC · SFZ", "formats",
            FontWeight.NORMAL, 12);
        drop.getChildren().addAll(glyph, title, formats);
        drop.setOnDragOver(event ->
        {
            if (!busy.get() && event.getDragboard().hasFiles())
            {
                event.acceptTransferModes(TransferMode.COPY);
                drop.setBorder(HOT);
            }
            event.consume();
        });
        drop.setOnDragExited(event -> drop.setBorder(DASHED));
        drop.setOnDragDropped(event ->
        {
            Dragboard board = event.getDragboard();
            boolean ok = board.hasFiles() && !busy.get();
            if (ok)
                addIncoming(board.getFiles().stream().map(file -> file.toPath()).toList());
            event.setDropCompleted(ok);
            drop.setBorder(DASHED);
            event.consume();
        });

        addFiles = Bits.tool("Add Files", "/gui/file-plus.svg", this::chooseFiles);
        addFolder = Bits.tool("Add Folder", "/gui/folder-plus.svg", this::chooseFolder);
        HBox add = Bits.segments(addFiles, addFolder);
        Label outputLabel = Bits.text("Output Directory", "field-label", FontWeight.MEDIUM, 12);
        Label path = new Label();
        path.getStyleClass().add("path-field");
        path.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(path, Priority.ALWAYS);
        path.textProperty().bind(output.map(value -> value == null || value.isBlank() ? "Choose a folder" : value));
        path.textFillProperty().bind(output.map(value -> value == null || value.isBlank() ? Theme.FAINT : Theme.PAPER));
        path.setTooltip(new Tooltip());
        output.addListener((obs, was, value) -> path.getTooltip().setText(value == null ? "" : value));
        chooseOutput = Bits.iconButton("/gui/folder.svg", false, this::chooseOutput);
        Region afterAdd = new Region();
        afterAdd.setMinWidth(72);
        afterAdd.setPrefWidth(72);
        HBox controls = new HBox(8, add, afterAdd, outputLabel, path, chooseOutput);
        controls.setAlignment(Pos.CENTER_LEFT);
        VBox panel = new VBox(12, drop, controls);
        panel.setPadding(new Insets(14));
        Theme.panel(panel, Theme.OUTER_RADIUS, Theme.OUTER_RADIUS, 0, 0);
        return panel;
    }

    private VBox queuePanel()
    {
        Label title = Bits.text("Conversion Queue", "panel-title", FontWeight.MEDIUM, 15);
        Label countLabel = new Label();
        countLabel.getStyleClass().add("kit-count");
        countLabel.setFont(Assets.font(FontWeight.MEDIUM, 12));
        countLabel.textProperty().bind(kits);
        clearSelected = Bits.tool("Clear Selected", null, this::clearSelected);
        clearAll = Bits.tool("Clear All", null, this::clearAll);
        HBox clears = Bits.segments(clearSelected, clearAll);
        HBox head = new HBox(10, title, spacer(), countLabel, clears);
        head.setAlignment(Pos.CENTER_LEFT);
        table = table();
        VBox.setVgrow(table, Priority.ALWAYS);
        VBox panel = new VBox(10, head, table);
        panel.setPadding(new Insets(14, 14, 12, 14));
        Theme.panel(panel, 0, 0, 0, 0);
        return panel;
    }

    private TableView<KitRow> table()
    {
        TableView<KitRow> table = new TableView<>(rows);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        table.getSelectionModel().setSelectionMode(javafx.scene.control.SelectionMode.MULTIPLE);
        table.setPlaceholder(Bits.text("No kits yet", "faint", FontWeight.NORMAL, 12));
        TableColumn<KitRow, String> kitName = column("Kit Name", 460, row -> row.name, true);
        kitName.setMinWidth(160);
        kitName.setMaxWidth(Double.MAX_VALUE);
        table.getColumns().add(kitName);
        table.getColumns().add(fixed(column("Format", 130, row -> row.format, false), 130));
        TableColumn<KitRow, String> pads = fixed(column("Pads", 72, row -> row.pads, false), 72);
        TableColumn<KitRow, String> layers = fixed(column("Layers", 72, row -> row.layers, false), 72);
        pads.setStyle("-fx-alignment: CENTER;");
        layers.setStyle("-fx-alignment: CENTER;");
        pads.getStyleClass().add("numeric");
        layers.getStyleClass().add("numeric");
        table.getColumns().add(pads);
        table.getColumns().add(layers);
        TableColumn<KitRow, GuiBatch.UiStatus> status = new TableColumn<>("Status");
        status.setSortable(false);
        status.setReorderable(false);
        status.setResizable(false);
        status.setCellValueFactory(cell -> cell.getValue().status);
        status.setCellFactory(column -> new StatusCell());
        table.getColumns().add(fixed(status, 150));
        table.getSelectionModel().getSelectedItems().addListener(
            (javafx.collections.ListChangeListener<KitRow>) change -> refreshActions());
        table.setRowFactory(view ->
        {
            var row = new javafx.scene.control.TableRow<KitRow>();
            row.setOnMouseClicked(event ->
            {
                if (event.getClickCount() == 2 && row.getItem() != null)
                    showDetail(row.getItem());
            });
            return row;
        });
        return table;
    }

    private TableColumn<KitRow, String> column(String title, double width,
        java.util.function.Function<KitRow, StringProperty> value, boolean named)
    {
        TableColumn<KitRow, String> column = new TableColumn<>(title);
        column.setPrefWidth(width);
        column.setSortable(false);
        column.setReorderable(false);
        column.setResizable(false);
        column.setCellValueFactory(cell -> value.apply(cell.getValue()));
        if (named)
        {
            column.setCellFactory(factory -> new TableCell<>()
            {
                {
                    setAlignment(Pos.CENTER_LEFT);
                    setTextOverrun(OverrunStyle.ELLIPSIS);
                    setWrapText(false);
                }

                @Override
                protected void updateItem(String item, boolean empty)
                {
                    super.updateItem(item, empty);
                    setText(empty ? null : item);
                    if (empty || getIndex() < 0 || getIndex() >= rows.size())
                    {
                        setTooltip(null);
                        return;
                    }
                    KitRow row = rows.get(getIndex());
                    Tooltip tip = new Tooltip(row.name.get() + "\n" + row.file);
                    tip.setShowDelay(javafx.util.Duration.millis(400));
                    setTooltip(tip);
                }
            });
        }
        return column;
    }

    private static <T> TableColumn<KitRow, T> fixed(TableColumn<KitRow, T> column, double width)
    {
        column.setMinWidth(width);
        column.setPrefWidth(width);
        column.setMaxWidth(width);
        column.setResizable(false);
        column.setReorderable(false);
        return column;
    }

    private VBox footerPanel()
    {
        Label stateLabel = new Label();
        stateLabel.textProperty().bind(state);
        stateLabel.setFont(Assets.font(FontWeight.MEDIUM, 12));
        Label countLabel = new Label();
        countLabel.getStyleClass().add("kit-count");
        countLabel.setFont(Assets.font(FontWeight.MEDIUM, 12));
        countLabel.textProperty().bind(count);
        HBox line = new HBox(stateLabel, spacer(), countLabel);
        line.setAlignment(Pos.CENTER_LEFT);
        progress = new ProgressBar(0);
        progress.setMaxWidth(Double.MAX_VALUE);
        Label summaryLabel = new Label();
        summaryLabel.getStyleClass().add("summary");
        summaryLabel.setFont(Assets.font(FontWeight.NORMAL, 12));
        summaryLabel.textProperty().bind(summary);
        viewReport = Bits.tool("View Report", null, this::viewReport);
        openOutput = Bits.tool("Open Output", null, this::openOutput);
        convert = Bits.accent("Convert Kits", this::convert);
        HBox actions = new HBox(8, summaryLabel, spacer(), viewReport, openOutput, convert);
        actions.setAlignment(Pos.CENTER_LEFT);
        VBox panel = new VBox(8, line, progress, actions);
        panel.setPadding(new Insets(12, 14, 12, 14));
        Theme.panel(panel, 0, 0, Theme.OUTER_RADIUS, Theme.OUTER_RADIUS);
        return panel;
    }

    private void chooseFiles()
    {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Add kits");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
            "Drum kits", "*.nbkt", "*.kt2", "*.kit", "*.mxgrp", "*.adg", "*.exs", "*.pgm", "*.xpm", "*.sfz"));
        List<java.io.File> chosen = chooser.showOpenMultipleDialog(stage);
        if (chosen != null)
            addIncoming(chosen.stream().map(java.io.File::toPath).toList());
    }

    private void chooseFolder()
    {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Add folder");
        java.io.File chosen = chooser.showDialog(stage);
        if (chosen != null)
            addIncoming(List.of(chosen.toPath()));
    }

    private void chooseOutput()
    {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Output directory");
        if (!output.get().isBlank())
        {
            Path current = Path.of(output.get());
            if (Files.isDirectory(current))
                chooser.setInitialDirectory(current.toFile());
        }
        java.io.File chosen = chooser.showDialog(stage);
        if (chosen == null)
            return;
        output.set(chosen.getAbsolutePath());
        Settings.output(chosen.getAbsolutePath());
        report = chosen.toPath().resolve("Conversion_Report.txt");
        if (!Files.isRegularFile(report))
            report = null;
        refreshActions();
    }

    private void addIncoming(List<Path> incoming)
    {
        work.execute(() ->
        {
            List<KitRow> added = new ArrayList<>();
            int ignored = 0;
            for (Path path : incoming)
            {
                try
                {
                    if (Files.isDirectory(path))
                    {
                        for (Path kit : SourceScan.kits(path))
                            if (!offer(added, path, kit))
                                ignored++;
                    }
                    else if (!offer(added, path.getParent(), path))
                        ignored++;
                }
                catch (IOException ex)
                {
                    Platform.runLater(() -> state.set(ex.getMessage() == null ? "Could not read that folder" : ex.getMessage()));
                }
            }
            int skippedFiles = ignored;
            Platform.runLater(() ->
            {
                rows.addAll(added);
                recount();
                if (!added.isEmpty() && !busy.get())
                    state.set("Ready");
                else if (added.isEmpty() && skippedFiles > 0 && !busy.get())
                    state.set("Those files are already in the queue or are not supported kits");
                refreshActions();
            });
        });
    }

    private boolean offer(List<KitRow> added, Path root, Path file) throws IOException
    {
        if (!SourceScan.supported(file))
            return false;
        Path key = file.toAbsolutePath().normalize();
        try
        {
            key = key.toRealPath();
        }
        catch (IOException ignored)
        {
        }
        synchronized (seen)
        {
            if (!seen.add(key))
                return false;
        }
        Path libraryRoot = root == null ? file.getParent() : root;
        added.add(new KitRow(libraryRoot, file, SourceScan.kitName(file), SourceScan.displayFormat(file)));
        return true;
    }

    private void clearSelected()
    {
        List<KitRow> selected = new ArrayList<>(table.getSelectionModel().getSelectedItems());
        forget(selected);
    }

    private void clearAll()
    {
        forget(new ArrayList<>(rows));
    }

    private void forget(List<KitRow> leaving)
    {
        synchronized (seen)
        {
            for (KitRow row : leaving)
            {
                try
                {
                    seen.remove(row.file.toRealPath());
                }
                catch (IOException ex)
                {
                    seen.remove(row.file.toAbsolutePath().normalize());
                }
            }
            rows.removeAll(leaving);
        }
        recount();
        if (!busy.get())
            state.set(rows.isEmpty() ? "Add kits to convert" : "Ready");
        refreshActions();
    }

    private void convert()
    {
        if (!busy.compareAndSet(false, true))
            return;
        Path directory = Path.of(output.get());
        List<GuiBatch.Request> requests = rows.stream().map(row -> new GuiBatch.Request(row.root, row.file)).toList();
        done = 0;
        converted = 0;
        warnings = 0;
        failed = 0;
        skipped = 0;
        notConvertible = 0;
        progress.setProgress(0);
        state.set("Converting kits…");
        recount();
        refreshActions();
        work.execute(() ->
        {
            try
            {
                GuiBatch.convert(requests, directory, new GuiBatch.Progress()
                {
                    @Override
                    public void item(GuiBatch.Request request, GuiBatch.Outcome outcome)
                    {
                        Platform.runLater(() -> apply(request, outcome));
                    }

                    @Override
                    public void finished(Path written)
                    {
                        Platform.runLater(() ->
                        {
                            report = written;
                            busy.set(false);
                            state.set(failed > 0 ? "Finished with errors" : "Finished");
                            refreshActions();
                        });
                    }
                });
            }
            catch (Exception ex)
            {
                Platform.runLater(() ->
                {
                    busy.set(false);
                    state.set(ex.getMessage() == null ? "Conversion failed" : ex.getMessage());
                    refreshActions();
                });
            }
        });
    }

    private void apply(GuiBatch.Request request, GuiBatch.Outcome outcome)
    {
        for (KitRow row : rows)
        {
            if (!row.file.equals(request.file()))
                continue;
            row.status.set(outcome.status());
            row.detail.set(outcome.detail());
            if (outcome.countsKnown())
            {
                row.pads.set(Integer.toString(outcome.pads()));
                row.layers.set(Integer.toString(outcome.layers()));
            }
            if (outcome.status() == GuiBatch.UiStatus.CONVERTING)
                break;
            done++;
            switch (outcome.status())
            {
                case CONVERTED -> converted++;
                case WARNING -> warnings++;
                case FAILED -> failed++;
                case SKIPPED -> skipped++;
                case NOT_CONVERTIBLE -> notConvertible++;
                default ->
                {
                }
            }
            progress.setProgress(rows.isEmpty() ? 0 : (double) done / rows.size());
            summary.set(summaryText());
            recount();
            break;
        }
    }

    private String summaryText()
    {
        String text = converted + " converted · " + warnings + " warnings · " + failed + " failed";
        if (skipped > 0)
            text += " · " + skipped + " skipped";
        if (notConvertible > 0)
            text += " · " + notConvertible + " not convertible";
        return text;
    }

    private void viewReport()
    {
        if (report == null || !Files.isRegularFile(report))
            return;
        try
        {
            Cards.text(stage, "Conversion Report", Files.readString(report));
        }
        catch (IOException ex)
        {
            state.set(ex.getMessage() == null ? "Could not open the report" : ex.getMessage());
        }
    }

    private void openOutput()
    {
        if (output.get().isBlank())
            return;
        Path directory = Path.of(output.get());
        if (Files.isDirectory(directory))
            Cards.openFolder(directory);
    }

    private void showDetail(KitRow row)
    {
        GuiBatch.UiStatus status = row.status.get();
        if (status != GuiBatch.UiStatus.WARNING && status != GuiBatch.UiStatus.FAILED
            && status != GuiBatch.UiStatus.NOT_CONVERTIBLE && status != GuiBatch.UiStatus.SKIPPED)
            return;
        if (row.detail.get().isBlank())
            return;
        Cards.text(stage, row.name.get(), row.detail.get());
    }

    private void recount()
    {
        int size = rows.size();
        kits.set(size == 1 ? "1 kit" : size + " kits");
        count.set(done + " / " + size);
    }

    private void refreshActions()
    {
        boolean running = busy.get();
        boolean hasOutput = !output.get().isBlank();
        addFiles.setDisable(running);
        addFolder.setDisable(running);
        chooseOutput.setDisable(running);
        clearSelected.setDisable(running || table == null || table.getSelectionModel().getSelectedItems().isEmpty());
        clearAll.setDisable(running || rows.isEmpty());
        viewReport.setDisable(report == null || !Files.isRegularFile(report));
        openOutput.setDisable(!hasOutput || !Files.isDirectory(Path.of(output.get())));
        convert.setDisable(running || rows.isEmpty() || !hasOutput);
        if (drop != null)
            drop.setOpacity(running ? 0.55 : 1);
    }

    private static final class StatusCell extends TableCell<KitRow, GuiBatch.UiStatus>
    {
        private final Circle dot = new Circle(3.5);
        private final Label label = new Label();
        private final HBox box = new HBox(8, dot, label);

        StatusCell()
        {
            setAlignment(Pos.CENTER_LEFT);
            box.setAlignment(Pos.CENTER_LEFT);
            box.setMaxHeight(Double.MAX_VALUE);
            label.setTextFill(Theme.PAPER);
            label.setFont(Assets.font(FontWeight.NORMAL, 13));
        }

        @Override
        protected void updateItem(GuiBatch.UiStatus item, boolean empty)
        {
            super.updateItem(item, empty);
            if (empty || item == null)
            {
                setGraphic(null);
                return;
            }
            label.setText(switch (item)
            {
                case PENDING -> "Pending";
                case CONVERTING -> "Converting";
                case CONVERTED -> "Converted";
                case WARNING -> "Warning";
                case FAILED -> "Failed";
                case NOT_CONVERTIBLE -> "Not Convertible";
                case SKIPPED -> "Skipped";
            });
            dot.setFill(switch (item)
            {
                case CONVERTED -> Theme.CONVERTED;
                case WARNING -> Theme.WARNING;
                case FAILED -> Theme.FAILED;
                case CONVERTING -> Theme.ACCENT;
                case NOT_CONVERTIBLE -> Theme.QUIET;
                default -> Theme.FAINT;
            });
            setGraphic(box);
        }
    }

    private static HBox spacer()
    {
        HBox box = new HBox();
        HBox.setHgrow(box, Priority.ALWAYS);
        return box;
    }

    void remember()
    {
        Settings.remember(stage);
        work.shutdownNow();
    }
}
