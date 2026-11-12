package io.github.green4j.tick.eod;

import com.epam.deltix.dfp.Decimal64Utils;
import io.github.green4j.tick.schema.Bar;
import io.github.green4j.tick.schema.Trade;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DayBarsTest {
    private static final long T0 = 1_731_400_020_000L; // the start of a minute

    @Test
    void everyTradeCountsTheLateOnesToo() {
        final DayBars bars = new DayBars();
        bars.add(trade("ACME", 10125, 100, T0 + 5_000));
        bars.add(trade("ACME", 10140, 50, T0 + 40_000));
        bars.add(trade("BOLT", 9930, 10, T0 + 61_000));
        bars.add(trade("ACME", 10110, 200, T0 + 50_000)); // it came after the live bar was released

        assertEquals(List.of(
                "ACME m0 open 10125 high 10140 low 10110 close 10110 volume 350 trades 3",
                "BOLT m1 open 9930 high 9930 low 9930 close 9930 volume 10 trades 1"), describe(bars));
        assertEquals(4, bars.trades());
    }

    private static List<String> describe(final DayBars bars) {
        final List<String> result = new ArrayList<>();
        bars.forEach(new Bar(), b -> result.add(b.getSymbol() + " m" + (b.getMinute() - T0) / 60_000
                + " open " + cents(b.getOpen()) + " high " + cents(b.getHigh()) + " low " + cents(b.getLow())
                + " close " + cents(b.getClose())
                + " volume " + b.getVolume() + " trades " + b.getTrades()));
        return result;
    }

    private static Trade trade(final String instrument, final long price, final long size, final long time) {
        final Trade trade = new Trade();
        trade.setSymbol("COBX:" + instrument); // as the data connector writes it
        trade.setPrice(Decimal64Utils.fromFixedPoint(price, 2));
        trade.setSize(size);
        trade.setExchangeTime(time);
        return trade;
    }

    private static long cents(final long price) {
        return Decimal64Utils.toFixedPoint(price, 2);
    }
}
