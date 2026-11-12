package io.github.green4j.tick.connector;

import java.util.Arrays;

/**
 * A fixed set of names, told apart without a scan and without allocation: the hash of a text, the one
 * {@link String#hashCode()} gives, picks the only name it can be, and one comparison confirms it. The table grows
 * once, when built, until no two names share a slot.
 */
final class Names {
    private final String[] slots;
    private final int mask;

    Names(final String... names) {
        slots = table(names);
        mask = slots.length - 1;
    }

    /**
     * @return the name equal to {@code text}, the same string every time, or {@code ""}
     */
    String of(final CharSequence text) {
        int hash = 0;
        for (int i = 0; i < text.length(); i++) {
            hash = 31 * hash + text.charAt(i);
        }
        final String name = slots[slot(hash) & mask];
        return name != null && name.contentEquals(text) ? name : "";
    }

    private static String[] table(final String[] names) {
        for (int size = Integer.highestOneBit(names.length) << 1; size <= 1 << 16; size <<= 1) {
            final String[] table = new String[size];
            boolean free = true;
            for (int i = 0; i < names.length && free; i++) {
                final int slot = slot(names[i].hashCode()) & (size - 1);
                free = table[slot] == null;
                table[slot] = names[i];
            }
            if (free) {
                return table;
            }
        }
        throw new IllegalArgumentException("No table without collisions for " + Arrays.toString(names));
    }

    private static int slot(final int hash) {
        return hash ^ (hash >>> 16);
    }
}
