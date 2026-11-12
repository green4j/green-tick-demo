package io.github.green4j.tick.schema;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The instruments behind the symbols of a cursor. In the raw stream a symbol is an instrument on a market,
 * {@code COBX:ACME}: TimeBase must not get one symbol of a stream from two loaders at once, so each data connector
 * writes only the symbols of its own market. A consumer across the markets finds the instrument of a message by the
 * cursor's entity index; it allocates only when the cursor meets a new symbol.
 */
public final class Instruments {
    public static final char SEPARATOR = ':';

    private final Map<String, Integer> indexes = new HashMap<>();
    private final List<String> names = new ArrayList<>();
    private int[] byEntity = new int[0];

    /**
     * @param entity the cursor's index of the symbol
     * @return the index of its instrument: 0, 1, ... in the order the instruments are met
     */
    public int indexOf(final int entity, final CharSequence symbol) {
        if (entity >= byEntity.length) {
            final int was = byEntity.length;
            byEntity = Arrays.copyOf(byEntity, Math.max(entity + 1, 2 * was));
            Arrays.fill(byEntity, was, byEntity.length, -1);
        }
        if (byEntity[entity] < 0) {
            byEntity[entity] = indexes.computeIfAbsent(instrumentOf(symbol), name -> {
                names.add(name);
                return names.size() - 1;
            });
        }
        return byEntity[entity];
    }

    /**
     * @return the name of the instrument of a symbol, the same string every time
     */
    public String nameOf(final int entity, final CharSequence symbol) {
        return names.get(indexOf(entity, symbol));
    }

    public String name(final int index) {
        return names.get(index);
    }

    public int size() {
        return names.size();
    }

    /**
     * @return {@code ACME} of {@code COBX:ACME}; a symbol without a market is the instrument itself
     */
    public static String instrumentOf(final CharSequence symbol) {
        final String s = symbol.toString();
        return s.substring(s.indexOf(SEPARATOR) + 1);
    }
}
