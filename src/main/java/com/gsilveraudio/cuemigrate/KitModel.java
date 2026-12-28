// cueMIGRATE
// Copyright (C) 2026 Greg Silver, GSILVER Audio
// SPDX-License-Identifier: GPL-3.0-only

package com.gsilveraudio.cuemigrate;

import java.util.ArrayList;
import java.util.List;

/** Values taken from the reader, plus the cueDRUM fields the writer must fill. */
final class KitModel
{
    /** cueDRUM holds this many layers on one pad. Further layers are omitted. */
    static final int MAX_LAYERS_PER_PAD = 16;

    final String name;
    final String sourceFile;
    final List<Pad> pads = new ArrayList<>();
    final List<String> notes = new ArrayList<>();
    /** Occupied source pads left out of the kit, each with pad number and cause. */
    final List<String> omissions = new ArrayList<>();
    /** Decoded musical parameters that are not written, with the affected pads. */
    final List<String> withheld = new ArrayList<>();
    /** One format-level note for parameters the reader does not decode. */
    String limitation = "";

    int cells;
    int zones;
    int placedLayers;
    int droppedForLimit;
    int droppedOther;
    int skipped;
    int unresolved;
    int unsupportedUnresolved;
    int unsupportedExported;
    int missingSamples;
    int readNotes;
    int readGains;
    int readPans;
    int readTunes;
    int readEnvelopes;
    int readTrims;
    int readReverses;
    int readChokes;
    int readPlayModes;
    int readGates;
    /** Maschine group with synthesizer or plug-in slots and no sample reference. */
    boolean unsupportedInstrument;

    KitModel(String name, String sourceFile)
    {
        this.name = name;
        this.sourceFile = sourceFile;
    }

    void omit(String line)
    {
        if (!omissions.contains(line))
            omissions.add(line);
    }

    static final class Pad
    {
        final int index;
        int note;
        boolean noteFromSource;
        int playMode;
        boolean playModeFromSource;
        double volume = -5;
        boolean volumeFromSource;
        double pan;
        boolean panFromSource;
        double pitch;
        boolean pitchFromSource;
        double attack;
        double decay = 170;
        double sustain = 100;
        double release = 90;
        boolean envelopeFromSource;
        boolean gate;
        boolean gateFromSource;
        int choke;
        boolean chokeFromSource;
        final List<Layer> layers = new ArrayList<>();

        Pad(int index, int note)
        {
            this.index = index;
            this.note = note;
        }
    }

    static final class Layer
    {
        String path = "";
        boolean missing;
        double volume;
        double pan;
        double pitch;
        double attack;
        double decay = 170;
        double sustain = 100;
        double release = 90;
        boolean envelopeFromSource;
        boolean reverse;
        int velLow = 1;
        int velHigh = 127;
        double start;
        double end = 1;
        boolean trimFromSource;
        String extension = "";
    }
}
