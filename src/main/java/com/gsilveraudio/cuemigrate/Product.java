// cueMIGRATE
// Copyright (C) 2026 Greg Silver, GSILVER Audio
// SPDX-License-Identifier: GPL-3.0-only

package com.gsilveraudio.cuemigrate;

/** Stable product identity. */
public final class Product
{
    public static final String NAME = "cueMIGRATE";
    public static final String VENDOR = "GSILVER Audio";
    public static final String DEVELOPER = "Greg Silver";
    public static final String VERSION = "1.0.0";
    public static final String BUNDLE_ID = "com.gsilveraudio.cuemigrate";
    public static final String CLI = "cuemigrate";
    public static final String LINUX_ID = "com.gsilveraudio.cuemigrate";
    public static final String WEBSITE = "https://gsilveraudio.com/cuemigrate";
    public static final String SOURCE = "https://github.com/GregSilverDEV/cueMIGRATE";
    /** Java preferences node for output directory and window position. */
    public static final String PREFERENCES_NODE = "com/gsilveraudio/cuemigrate";
    /**
     * Windows upgrade UUID. Stable for the life of the product.
     * Not an AU, VST3, or JUCE identifier.
     */
    public static final String WINDOWS_UPGRADE_UUID = "420115f0-d6ad-4bca-ba25-a0e44e7b21bd";

    private Product()
    {
    }
}
