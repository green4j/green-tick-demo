package io.github.green4j.tick.aggregator;

import com.epam.deltix.dfp.Decimal64Utils;
import com.epam.deltix.qsrv.hf.pub.ExchangeCodec;
import com.epam.deltix.streaming.MessageChannel;
import com.epam.deltix.timebase.messages.InstrumentMessage;
import io.github.green4j.tick.schema.Bar;
import io.github.green4j.tick.schema.ConsolidatedQuote;
import io.github.green4j.tick.schema.Quote;
import io.github.green4j.tick.schema.Trade;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TickAggregatorTest {
    private static final long T0 = 1_731_400_020_000L; // the start of a minute

    private final List<String> bbo = new ArrayList<>();
    private final List<String> bars = new ArrayList<>();
    private final TickAggregator aggregator = new TickAggregator(
            channel(m -> describe((ConsolidatedQuote) m), bbo),
            channel(m -> describe((Bar) m), bars),
            T0 + 1_000);

    @Test
    void bestBidAndBestAskComeFromEitherMarket() {
        quote("COBX", 10120, -2, 10130, -2, 1);
        quote("TTNX", 10122, -2, 10133, -2, 2);

        assertEquals(List.of(
                "ACME 101.20 COBX / 101.30 COBX spread 0.10 at 1",
                "ACME 101.22 TTNX / 101.30 COBX spread 0.08 at 2"), bbo);
    }

    @Test
    void nothingIsWrittenWhenTheBestDoesNotChange() {
        quote("COBX", 10120, -2, 10130, -2, 1);
        quote("TTNX", 10110, -2, 10140, -2, 2); // worse on both sides
        quote("COBX", 1012, -1, 10130, -2, 3); // 101.2 is 101.20

        assertEquals(List.of("ACME 101.20 COBX / 101.30 COBX spread 0.10 at 1"), bbo);
    }

    @Test
    void aCrossedMarketIsWrittenAsItIs() {
        quote("COBX", 10120, -2, 10130, -2, 1);
        quote("TTNX", 10135, -2, 10140, -2, 2);

        assertEquals("ACME 101.35 TTNX / 101.30 COBX spread -0.05 at 2", bbo.get(1));
    }

    @Test
    void warmUpUpdatesTheStateButWritesNothing() {
        aggregator.onMessage(entityOf("COBX"), quoteOf("COBX", 10120, -2, 10130, -2, 1), false);
        quote("TTNX", 10122, -2, 10133, -2, 2);

        assertEquals(List.of("ACME 101.22 TTNX / 101.30 COBX spread 0.08 at 2"), bbo);
    }

    @Test
    void theClockReleasesABarByExchangeTime() {
        trade("COBX", 10125, 100, T0 + 5_000);
        trade("TTNX", 10140, 50, T0 + 40_000);
        trade("COBX", 10110, 200, T0 + 20_000); // reported late, still in its minute

        aggregator.release(T0 + 60_249);
        assertEquals(List.of(), bars);

        aggregator.release(T0 + 60_250);
        assertEquals(List.of("ACME m0 open 101.25 high 101.40 low 101.10 close 101.40 volume 350 trades 3"), bars);
    }

    @Test
    void aTradeInTheWaitStillCounts() {
        trade("COBX", 10125, 100, T0 + 59_900); // arrives after the minute, before the release

        aggregator.release(T0 + 60_250);
        assertEquals(List.of("ACME m0 open 101.25 high 101.25 low 101.25 close 101.25 volume 100 trades 1"), bars);
    }

    @Test
    void aTradeAfterTheReleaseIsIgnoredAndCounted() {
        trade("COBX", 10125, 100, T0 + 5_000);
        aggregator.release(T0 + 60_250);

        trade("TTNX", 10200, 300, T0 + 50_000);
        aggregator.release(T0 + 120_250);

        assertEquals(1, bars.size());
        assertEquals(1, aggregator.late());
    }

    @Test
    void theNextMinuteHasABarOfItsOwn() {
        trade("COBX", 10125, 100, T0 + 30_000);
        trade("TTNX", 10130, 100, T0 + 70_000);

        aggregator.release(T0 + 120_250);
        assertEquals(List.of(
                "ACME m0 open 101.25 high 101.25 low 101.25 close 101.25 volume 100 trades 1",
                "ACME m1 open 101.30 high 101.30 low 101.30 close 101.30 volume 100 trades 1"), bars);
    }

    private void quote(final String market, final long bid, final int bidExponent, final long ask,
                       final int askExponent, final long time) {
        aggregator.onMessage(entityOf(market), quoteOf(market, bid, bidExponent, ask, askExponent, time), true);
    }

    private void trade(final String market, final long price, final long size, final long time) {
        final Trade trade = new Trade();
        trade.setSymbol(market + ":ACME");
        trade.setMarket(ExchangeCodec.codeToLong(market));
        trade.setPrice(Decimal64Utils.fromFixedPoint(price, 2));
        trade.setSize(size);
        trade.setExchangeTime(time);
        aggregator.onMessage(entityOf(market), trade, true);
    }

    /**
     * The index a cursor gives the symbol: each market's ACME is a symbol of its own.
     */
    private static int entityOf(final String market) {
        return market.equals("COBX") ? 0 : 1;
    }

    private static Quote quoteOf(final String market, final long bid, final int bidExponent, final long ask,
                                 final int askExponent, final long time) {
        final Quote quote = new Quote();
        quote.setSymbol(market + ":ACME");
        quote.setMarket(ExchangeCodec.codeToLong(market));
        quote.setBid(Decimal64Utils.fromFixedPoint(bid, -bidExponent));
        quote.setAsk(Decimal64Utils.fromFixedPoint(ask, -askExponent));
        quote.setExchangeTime(time);
        return quote;
    }

    private static MessageChannel<InstrumentMessage> channel(final Function<InstrumentMessage, String> describe,
                                                             final List<String> to) {
        return new MessageChannel<>() {
            @Override
            public void send(final InstrumentMessage message) {
                to.add(describe.apply(message)); // the aggregator reuses its messages, so keep a copy
            }

            @Override
            public void close() {
            }
        };
    }

    private static String describe(final ConsolidatedQuote q) {
        return q.getSymbol() + " " + decimal(q.getBid()) + " "
                + ExchangeCodec.longToCode(q.getBidMarket()) + " / " + decimal(q.getAsk()) + " "
                + ExchangeCodec.longToCode(q.getAskMarket()) + " spread "
                + decimal(q.getSpread()) + " at " + q.getExchangeTime();
    }

    private static String describe(final Bar b) {
        return b.getSymbol() + " m" + (b.getMinute() - T0) / 60_000
                + " open " + decimal(b.getOpen())
                + " high " + decimal(b.getHigh())
                + " low " + decimal(b.getLow())
                + " close " + decimal(b.getClose())
                + " volume " + b.getVolume() + " trades " + b.getTrades();
    }

    private static String decimal(final long value) { // at its own scale: 101.20 stays 101.20
        return BigDecimal.valueOf(Decimal64Utils.getUnscaledValue(value), Decimal64Utils.getScale(value)).toPlainString();
    }
}
