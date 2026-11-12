package io.github.green4j.tick.aggregator;

import io.github.green4j.tick.schema.Bar;
import io.github.green4j.tick.schema.BarBuilder;
import io.github.green4j.tick.schema.Trade;

/**
 * The open one-minute bars of one instrument: at most two, the minute that waits for its release and the current
 * one. A bar is kept in the slot of its minute's parity.
 */
final class Bars {
    private final String symbol;
    private final BarBuilder[] slots = {new BarBuilder(), new BarBuilder()};

    Bars(final CharSequence symbol) {
        this.symbol = symbol.toString(); // once per instrument
    }

    void onTrade(final long minute, final Trade trade) {
        final BarBuilder slot = slots[parity(minute)];
        if (slot.minute() != minute) {
            slot.start(minute);
        }
        slot.add(trade);
    }

    /**
     * @return {@code true} if there was a bar of this minute, now written to {@code out}
     */
    boolean release(final long minute, final Bar out) {
        final BarBuilder slot = slots[parity(minute)];
        if (slot.minute() != minute) {
            return false;
        }
        slot.writeTo(symbol, out);
        slot.clear();
        return true;
    }

    private static int parity(final long minute) {
        return (int) (minute / 60_000 & 1);
    }
}
