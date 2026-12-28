// cueMIGRATE
// Copyright (C) 2026 Greg Silver, GSILVER Audio
// SPDX-License-Identifier: GPL-3.0-only

package com.gsilveraudio.cuemigrate;

/**
 * Physical pad index from a cell matrix. The MIDI note is not an input:
 * cueDRUM keeps pad position and note as separate values.
 *
 * <p>Storage is a 16-column matrix. The visible rows and columns come from the
 * kit when the reader can supply them. Cells outside that matrix are not pads.
 * The MIDI note is not used. Empty cells inside the matrix stay empty.
 */
final class PadPlacement
{
    static final int MATRIX_COLUMNS = 16;
    static final int STORAGE_ROWS = 8;
    static final int PADS = 128;
    /** Cell is outside the active matrix and must not be placed. */
    static final int OUTSIDE = -2;

    private PadPlacement()
    {
    }

    static int occupiedColumns(int maxColumn)
    {
        if (maxColumn < 0)
            return 1;
        return Math.min(maxColumn, MATRIX_COLUMNS - 1) + 1;
    }

    /** Fallback when the file does not yield a matrix: 8 storage rows, occupied columns. */
    static int padIndex(int groupIndex, int occupiedColumns)
    {
        return padIndex(groupIndex, occupiedColumns, STORAGE_ROWS);
    }

    /** @return pad index 0–127, {@link #OUTSIDE} when the cell is outside the matrix, or -1 when it cannot be placed */
    static int padIndex(int groupIndex, int columns, int rows)
    {
        if (groupIndex < 0 || columns < 1 || rows < 1)
            return -1;
        int row = groupIndex / MATRIX_COLUMNS;
        int column = groupIndex % MATRIX_COLUMNS;
        if (row >= rows || column >= columns)
            return OUTSIDE;
        int pad = row * columns + column;
        return pad < PADS ? pad : -1;
    }
}
