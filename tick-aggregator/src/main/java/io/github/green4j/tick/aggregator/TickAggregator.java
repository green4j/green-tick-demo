package io.github.green4j.tick.aggregator;

import com.epam.deltix.qsrv.hf.tickdb.pub.DXTickDB;
import com.epam.deltix.qsrv.hf.tickdb.pub.SelectionOptions;
import com.epam.deltix.qsrv.hf.tickdb.pub.TickCursor;
import com.epam.deltix.qsrv.hf.tickdb.pub.TickLoader;
import com.epam.deltix.streaming.MessageChannel;
import com.epam.deltix.timebase.messages.InstrumentMessage;
import com.epam.deltix.util.concurrent.UnavailableResourceException;
import io.github.green4j.tick.schema.Bar;
import io.github.green4j.tick.schema.ConsolidatedQuote;
import io.github.green4j.tick.schema.Instruments;
import io.github.green4j.tick.schema.LiveSetting;
import io.github.green4j.tick.schema.Quote;
import io.github.green4j.tick.schema.Streams;
import io.github.green4j.tick.schema.Trade;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.concurrent.locks.LockSupport;

/**
 * The aggregator: reads the trades and quotes of all the markets and keeps what is current across them, the
 * consolidated quote and the one-minute trade bars. It writes its results to TimeBase and serves nothing.
 * <p>
 * A trade goes to the bar of its minute by exchange time. The bar of a minute is released by the wall clock, 250 ms
 * after the minute ends: a trade that comes later for a released minute is ignored and counted as late. End of day
 * recomputes the bars with every trade. The delay follows {@code ticks/config/release-delay-ms} in discas, live.
 * <p>
 * Nothing is allocated per message: the state of an instrument is found by the index the TimeBase cursor gives its
 * symbol on a market, and the output messages are reused. Nothing is locked either: one thread reads the cursor
 * and, between messages and while none come, releases the minutes by the wall clock.
 */
public final class TickAggregator {
    static final String TIMEBASE = System.getenv().getOrDefault("TIMEBASE_URL", "dxtick://localhost:8011");
    static final long MINUTE = 60_000;
    static final long RELEASE_DELAY = // a small wait for the trades still on their way
            Long.parseLong(System.getenv().getOrDefault("RELEASE_DELAY_MS", "250"));
    static final long CLOCK_TICK_NS = 50_000_000; // how long the reader waits for a message before the clock

    private final MessageChannel<InstrumentMessage> bboOut;
    private final MessageChannel<InstrumentMessage> barsOut;
    private final ConsolidatedQuote bbo = new ConsolidatedQuote();
    private final Bar bar = new Bar();
    private final Instruments instruments = new Instruments(); // COBX:ACME and TTNX:ACME are ACME
    private Book[] books = new Book[64]; // both by the index of the instrument
    private Bars[] bars = new Bars[64];

    private volatile long releaseDelay = RELEASE_DELAY;
    private long nextRelease; // the oldest minute not released yet
    private long late;

    public TickAggregator(final MessageChannel<InstrumentMessage> bboOut, final MessageChannel<InstrumentMessage> barsOut,
                      final long now) {
        this.bboOut = bboOut;
        this.barsOut = barsOut;
        nextRelease = minuteOf(now - RELEASE_DELAY);
    }

    /**
     * Where to start reading after a restart: the oldest minute not released yet. Earlier minutes were released by
     * the instance before, so nothing is written twice.
     */
    public long firstOpenMinute() {
        return nextRelease;
    }

    /**
     * @param entity the cursor's index of the message's symbol
     * @param write  whether to write the consolidated quote, or only to update the state
     */
    public void onMessage(final int entity, final InstrumentMessage message, final boolean write) {
        final int instrument = instruments.indexOf(entity, message.getSymbol());
        if (message instanceof Quote quote) {
            final Book book = book(instrument);
            if (book.onQuote(quote) && write) {
                book.writeTo(bbo);
                bbo.setSymbol(instruments.name(instrument));
                bbo.setTimeStampMs(InstrumentMessage.TIMESTAMP_UNKNOWN);
                bbo.setExchangeTime(quote.getExchangeTime());
                bboOut.send(bbo);
            }
        } else if (message instanceof Trade trade) {
            final long minute = minuteOf(trade.getExchangeTime());
            if (minute < nextRelease) {
                late++; // its bar is released already
            } else if (minute <= nextRelease + MINUTE) { // at most two minutes are open
                bars(instrument).onTrade(minute, trade);
            }
        }
    }

    /**
     * Releases every minute that ended at least 250 ms before {@code now}. Called by the reader between messages.
     */
    public void release(final long now) {
        while (nextRelease + MINUTE + releaseDelay <= now) {
            int released = 0;
            for (int i = 0; i < instruments.size(); i++) {
                if (bars[i] != null && bars[i].release(nextRelease, bar)) {
                    bar.setTimeStampMs(InstrumentMessage.TIMESTAMP_UNKNOWN);
                    barsOut.send(bar);
                    released++;
                }
            }
            System.out.printf("%s released: %d bars, %d late trades so far%n",
                    Instant.ofEpochMilli(nextRelease), released, late); // once a minute
            nextRelease += MINUTE;
        }
    }

    public long late() {
        return late;
    }

    private Book book(final int instrument) {
        grow(instrument);
        if (books[instrument] == null) {
            books[instrument] = new Book();
        }
        return books[instrument];
    }

    private Bars bars(final int instrument) {
        grow(instrument);
        if (bars[instrument] == null) {
            bars[instrument] = new Bars(instruments.name(instrument));
        }
        return bars[instrument];
    }

    private void grow(final int instrument) {
        if (instrument >= books.length) {
            books = Arrays.copyOf(books, Math.max(instrument + 1, books.length * 2));
            bars = Arrays.copyOf(bars, books.length);
        }
    }

    static long minuteOf(final long time) {
        return time - Math.floorMod(time, MINUTE);
    }

    /**
     * A new delay applies from the next minute to release.
     */
    public void releaseDelay(final long millis) {
        releaseDelay = millis;
    }

    @SuppressWarnings("try") // the live setting is only held open
    public static void main(final String[] args) {
        final LocalDate today = Streams.today();
        final long startedAt = System.currentTimeMillis();
        try (DXTickDB db = Streams.connect(TIMEBASE);
             TickLoader<InstrumentMessage> bboOut = Streams.loader(
                     Streams.getOrCreate(db, Streams.bbo(today), ConsolidatedQuote.class));
             TickLoader<InstrumentMessage> barsOut = Streams.loader(
                     Streams.getOrCreate(db, Streams.bars(today), Bar.class))) {
            final TickAggregator aggregator = new TickAggregator(bboOut, barsOut, startedAt);

            try (LiveSetting live = LiveSetting.watch("release-delay-ms", "tick-aggregator", RELEASE_DELAY, ms -> {
                     if (ms >= 0) {
                         aggregator.releaseDelay(ms);
                         System.out.printf("bars released %d ms after their minute, from discas%n", ms);
                     }
                 });
                 TickCursor cursor = Streams.getOrCreate(db, Streams.ticks(today), Trade.class, Quote.class)
                         .select(aggregator.firstOpenMinute(), new SelectionOptions(false, true))) {
                final Thread reader = Thread.currentThread();
                cursor.setAvailabilityListener(() -> LockSupport.unpark(reader)); // next() no longer blocks
                System.out.printf("TickAggregator: %s -> %s, %s%n",
                        Streams.ticks(today), Streams.bbo(today), Streams.bars(today));
                while (true) {
                    try {
                        if (!cursor.next()) {
                            return;
                        }
                        final InstrumentMessage message = cursor.getMessage();
                        aggregator.onMessage(cursor.getCurrentEntityIndex(), message,
                                message.getTimeStampMs() >= startedAt);
                    } catch (final UnavailableResourceException noMessageYet) { // a preallocated instance
                        LockSupport.parkNanos(CLOCK_TICK_NS); // until a message comes, or the clock is due
                    }
                    aggregator.release(System.currentTimeMillis());
                }
            }
        }
    }
}
