package io.github.green4j.tick.schema;

import com.epam.deltix.dfp.Decimal;
import com.epam.deltix.dfp.Decimal64Utils;

/**
 * Builds the one-minute bar of an instrument from its trades, in whatever order they come: open and close are the
 * first and the last trade of the minute by exchange time. The aggregator builds the live bars with it, end of day
 * the final ones, with every trade: the same rule, so only the late trades make them differ.
 */
public final class BarBuilder {
    private long minute = -1;
    @Decimal
    private long open;
    private long openTime;
    @Decimal
    private long high;
    @Decimal
    private long low;
    @Decimal
    private long close;
    private long closeTime;
    private long volume;
    private long trades;

    /**
     * @return the minute being built, or {@code -1}
     */
    public long minute() {
        return minute;
    }

    public void start(final long minute) {
        this.minute = minute;
        openTime = Long.MAX_VALUE;
        closeTime = Long.MIN_VALUE;
        volume = 0;
        trades = 0;
    }

    public void add(final Trade trade) {
        @Decimal final long price = trade.getPrice();
        final long time = trade.getExchangeTime();
        if (time < openTime) { // trades come out of exchange-time order
            openTime = time;
            open = price;
        }
        if (time >= closeTime) {
            closeTime = time;
            close = price;
        }
        if (trades == 0 || Decimal64Utils.compareTo(price, high) > 0) {
            high = price;
        }
        if (trades == 0 || Decimal64Utils.compareTo(price, low) < 0) {
            low = price;
        }
        volume += trade.getSize();
        trades++;
    }

    public void clear() {
        minute = -1;
    }

    public void writeTo(final CharSequence instrument, final Bar out) {
        out.setSymbol(instrument);
        out.setMinute(minute);
        out.setOpen(open);
        out.setHigh(high);
        out.setLow(low);
        out.setClose(close);
        out.setVolume(volume);
        out.setTrades(trades);
    }
}
