package io.github.green4j.tick.eod;

import io.github.green4j.tick.schema.Bar;
import io.github.green4j.tick.schema.BarBuilder;
import io.github.green4j.tick.schema.Instruments;
import io.github.green4j.tick.schema.Trade;

import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * The one-minute bars of a whole day, from every trade, by minute and then by instrument: the order they are
 * written to the history in. A batch, so it may allocate.
 */
final class DayBars {
    private final TreeMap<Long, TreeMap<String, BarBuilder>> byMinute = new TreeMap<>();
    private long trades;

    void add(final Trade trade) {
        final long time = trade.getExchangeTime();
        final long minute = time - Math.floorMod(time, 60_000L);
        byMinute.computeIfAbsent(minute, m -> new TreeMap<>())
                .computeIfAbsent(Instruments.instrumentOf(trade.getSymbol()), i -> {
                    final BarBuilder bar = new BarBuilder();
                    bar.start(minute);
                    return bar;
                })
                .add(trade);
        trades++;
    }

    long trades() {
        return trades;
    }

    /**
     * Writes every bar to {@code out}, one by one, into the same reused message.
     */
    void forEach(final Bar bar, final Consumer<Bar> out) {
        for (final TreeMap<String, BarBuilder> minute : byMinute.values()) {
            for (final Map.Entry<String, BarBuilder> instrument : minute.entrySet()) {
                instrument.getValue().writeTo(instrument.getKey(), bar);
                out.accept(bar);
            }
        }
    }
}
