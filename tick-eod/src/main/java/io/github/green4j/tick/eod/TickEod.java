package io.github.green4j.tick.eod;

import com.epam.deltix.qsrv.hf.tickdb.pub.DXTickDB;
import com.epam.deltix.qsrv.hf.tickdb.pub.DXTickStream;
import com.epam.deltix.qsrv.hf.tickdb.pub.SelectionOptions;
import com.epam.deltix.qsrv.hf.tickdb.pub.TickCursor;
import com.epam.deltix.qsrv.hf.tickdb.pub.TickLoader;
import com.epam.deltix.qsrv.hf.tickdb.pub.lock.DBLock;
import com.epam.deltix.qsrv.hf.tickdb.pub.lock.LockType;
import com.epam.deltix.qsrv.hf.tickdb.pub.lock.StreamLockedException;
import com.epam.deltix.timebase.messages.InstrumentMessage;
import io.github.green4j.tick.schema.Bar;
import io.github.green4j.tick.schema.Streams;
import io.github.green4j.tick.schema.Trade;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;

/**
 * End of day: recomputes the one-minute bars of a day from every trade, the late ones included, and writes them to
 * the history TimeBase, which stands in for object storage. The live bars were final 250 ms after their minute;
 * these are final for good. A batch: it runs once a day, reads the whole day and exits.
 */
public final class TickEod {
    static final String TIMEBASE = System.getenv().getOrDefault("TIMEBASE_URL", "dxtick://localhost:8011");
    static final String HISTORY = System.getenv().getOrDefault("HISTORY_URL", "dxtick://localhost:8012");
    static final LocalDate DAY = LocalDate.parse(System.getenv().getOrDefault("DAY", Streams.today().toString()));
    static final long LOCK_WAIT_MS = 5_000;

    private TickEod() {
    }

    public static void main(final String[] args) {
        try (DXTickDB db = Streams.connect(TIMEBASE); DXTickDB history = Streams.connect(HISTORY)) {
            final DXTickStream ticks = db.getStream(Streams.ticks(DAY));
            if (ticks == null) {
                System.out.printf("%s: no %s in TimeBase%n", DAY, Streams.ticks(DAY));
                System.exit(1);
            }
            final DayBars bars = new DayBars();
            try (TickCursor cursor = ticks.select(Streams.startOf(DAY),
                    new SelectionOptions(false, false), new String[] {Trade.class.getName()})) {
                while (cursor.next()) {
                    bars.add((Trade) cursor.getMessage());
                }
            }
            final int written = write(history, bars);
            if (written < 0) {
                System.exit(1);
            }
            System.out.printf("%s: %d bars from %d trades into the history%n", DAY, written, bars.trades());
            compareWithLive(db, bars);
        }
        System.exit(0); // the TimeBase client leaves threads behind
    }

    /**
     * Writes the bars of the day to the history under an exclusive write lock of TimeBase: while it is held, the
     * server refuses any other writer - another end of day, or one whose piplex lease has run out - to load, clear
     * or delete the stream. A rerun of the same day replaces what an earlier one wrote.
     *
     * @return the bars written, or -1 if another writer holds the stream
     */
    private static int write(final DXTickDB history, final DayBars bars) {
        final DXTickStream stream = Streams.getOrCreate(history, Streams.bars(DAY), Bar.class);
        final DBLock lock;
        try {
            lock = stream.tryLock(LockType.WRITE, LOCK_WAIT_MS);
        } catch (final StreamLockedException locked) {
            System.out.printf("%s: another end of day is writing it, refused: %s%n", DAY, locked.getMessage());
            return -1;
        }
        try {
            stream.clear();
            final int[] written = {0};
            try (TickLoader<InstrumentMessage> loader = Streams.loader(stream)) {
                bars.forEach(new Bar(), bar -> {
                    loader.send(bar);
                    written[0]++;
                });
            }
            return written[0];
        } finally {
            lock.release();
        }
    }

    /**
     * Which live bars the late trades changed.
     */
    private static void compareWithLive(final DXTickDB db, final DayBars bars) {
        final Map<String, long[]> live = new HashMap<>(); // instrument and minute -> trades, volume
        final DXTickStream liveBars = db.getStream(Streams.bars(DAY));
        if (liveBars != null) {
            try (TickCursor cursor = liveBars.select(Streams.startOf(DAY), new SelectionOptions(false, false))) {
                while (cursor.next()) {
                    final Bar bar = (Bar) cursor.getMessage();
                    live.put(bar.getSymbol() + " " + bar.getMinute(), new long[] {bar.getTrades(), bar.getVolume()});
                }
            }
        }
        final long[] differ = {0, 0}; // bars, trades
        bars.forEach(new Bar(), bar -> {
            final long[] was = live.get(bar.getSymbol() + " " + bar.getMinute());
            if (was != null && was[0] != bar.getTrades()) {
                differ[1] += bar.getTrades() - was[0];
                if (differ[0]++ < 3) {
                    System.out.printf("  %s %s: live %d trades, volume %d; end of day %d trades, volume %d%n",
                            bar.getSymbol(), LocalTime.ofInstant(Instant.ofEpochMilli(bar.getMinute()), ZoneOffset.UTC),
                            was[0], was[1], bar.getTrades(), bar.getVolume());
                }
            }
        });
        System.out.printf("%d of %d live bars differ by %d trades: the ones that came after their release%n",
                differ[0], live.size(), differ[1]);
    }
}
