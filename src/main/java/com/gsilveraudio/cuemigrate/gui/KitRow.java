// cueMIGRATE
// Copyright (C) 2026 Greg Silver, GSILVER Audio
// SPDX-License-Identifier: GPL-3.0-only

package com.gsilveraudio.cuemigrate.gui;

import java.nio.file.Path;

import com.gsilveraudio.cuemigrate.GuiBatch;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

final class KitRow
{
    final Path root;
    final Path file;
    final StringProperty name = new SimpleStringProperty();
    final StringProperty format = new SimpleStringProperty();
    final StringProperty pads = new SimpleStringProperty("—");
    final StringProperty layers = new SimpleStringProperty("—");
    final ObjectProperty<GuiBatch.UiStatus> status = new SimpleObjectProperty<>(GuiBatch.UiStatus.PENDING);
    final StringProperty detail = new SimpleStringProperty("");

    KitRow(Path root, Path file, String name, String format)
    {
        this.root = root;
        this.file = file;
        this.name.set(name);
        this.format.set(format);
    }

    String statusText()
    {
        return switch (status.get())
        {
            case PENDING -> "Pending";
            case CONVERTING -> "Converting";
            case CONVERTED -> "Converted";
            case WARNING -> "Warning";
            case FAILED -> "Failed";
            case NOT_CONVERTIBLE -> "Not Convertible";
            case SKIPPED -> "Skipped";
        };
    }
}
