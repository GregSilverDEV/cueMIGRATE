// Ported from NITools src/formats/ni_container.py (FormatError).
// Original: NITools, https://github.com/joanroig/nitools
// Copyright (C) Moai Beats (Joan Roig). Java port Copyright (C) 2026 Greg Silver, GSILVER Audio.
// SPDX-License-Identifier: GPL-3.0-only
// Upstream commit c4a88f81a5d31d1826bd67d2bab0464cfc236b62

package com.gsilveraudio.cuemigrate;

/** The file is malformed or uses an unsupported serialization variant. */
final class NiFormatException extends Exception
{
    NiFormatException(String message)
    {
        super(message);
    }
}
