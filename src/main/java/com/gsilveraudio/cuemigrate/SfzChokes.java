// cueMIGRATE
// Copyright (C) 2026 Greg Silver, GSILVER Audio
// SPDX-License-Identifier: GPL-3.0-only

package com.gsilveraudio.cuemigrate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Maps a reader's exclusive-group id per pad onto cueDRUM choke groups.
 * A group used by one pad only cuts that pad and is not a choke group.
 * Shared groups are numbered from 1 in ascending source-id order, at most 8.
 * The source id itself is not the cueDRUM group number.
 */
final class SfzChokes
{
    private SfzChokes()
    {
    }

    static Assignment assign(int[] exclusiveGroupByPad)
    {
        Map<Integer, List<Integer>> pads = new TreeMap<>();
        for (int index = 0; index < exclusiveGroupByPad.length; index++)
        {
            int group = exclusiveGroupByPad[index];
            if (group > 0)
                pads.computeIfAbsent(group, ignored -> new ArrayList<>()).add(index);
        }
        int[] choke = new int[exclusiveGroupByPad.length];
        int singletons = 0;
        List<Integer> omitted = new ArrayList<>();
        int next = 1;
        for (Map.Entry<Integer, List<Integer>> entry : pads.entrySet())
        {
            if (entry.getValue().size() < 2)
            {
                singletons++;
                continue;
            }
            if (next > 8)
            {
                omitted.add(entry.getKey());
                continue;
            }
            for (int index : entry.getValue())
                choke[index] = next;
            next++;
        }
        return new Assignment(choke, singletons, List.copyOf(omitted));
    }

    record Assignment(int[] chokeByPad, int singletons, List<Integer> omitted)
    {
    }
}
