package io.github.green4j.tick.query;

import com.epam.deltix.qsrv.hf.pub.RawMessage;
import io.github.green4j.d4m.common.UnsafeBuffer;
import io.github.green4j.d4m.sequence.EvictionQueue;
import io.github.green4j.d4m.sequence.HeapChunkAllocator;
import io.github.green4j.d4m.sequence.MmapChunkAllocator;
import io.github.green4j.d4m.sequence.Sequence;

import java.io.File;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The whole day of every instrument in d4m-sequence: its trades ordered by exchange time, its bars by minute. A
 * late trade is inserted in its place while readers go on with the snapshot they started with. The hot chunks are
 * on the heap, the rest in memory-mapped files. Entries are the bytes TimeBase keeps; a trade has its receive
 * time in front.
 */
final class History {
    static final int RECEIVED_SIZE = 8;
    private static final int CHUNK_SIZE = 64 * 1024;

    private final HeapChunkAllocator heap;
    private final MmapChunkAllocator mmap;
    private final EvictionQueue evictions = new EvictionQueue();
    private final Map<String, Sequence> trades = new ConcurrentHashMap<>(); // for the readers, by instrument
    private final Map<String, Sequence> bars = new ConcurrentHashMap<>();

    // the writer's: the one thread which reads the streams
    private Sequence[] tradesByIndex = new Sequence[64]; // by the index of the instrument
    private Sequence[] barsByIndex = new Sequence[64];
    private UnsafeBuffer entry = new UnsafeBuffer(new byte[256]);

    History(final long memory, final File folder) {
        final AtomicLong epochs = new AtomicLong();
        heap = new HeapChunkAllocator(CHUNK_SIZE, 1, memory, epochs);
        mmap = new MmapChunkAllocator(CHUNK_SIZE, folder, false, epochs);
    }

    Sequence trades(final String instrument) {
        return trades.get(instrument);
    }

    Sequence bars(final String instrument) {
        return bars.get(instrument);
    }

    /**
     * @param instrument the index of the instrument, both markets' trades go to its one sequence
     */
    void addTrade(final int instrument, final String name, final RawMessage raw, final long exchangeTime) {
        tradesByIndex = grow(tradesByIndex, instrument);
        if (tradesByIndex[instrument] == null) {
            tradesByIndex[instrument] = create(trades, name, "trades-");
        }
        if (entry.capacity() < RECEIVED_SIZE + raw.length) {
            entry = new UnsafeBuffer(new byte[2 * (RECEIVED_SIZE + raw.length)]);
        }
        entry.putLong(0, raw.getTimeStampMs());
        entry.putBytes(RECEIVED_SIZE, raw.data, raw.offset, raw.length);
        add(tradesByIndex[instrument], exchangeTime, entry, RECEIVED_SIZE + raw.length);
    }

    void addBar(final int instrument, final String name, final RawMessage raw, final long minute) {
        barsByIndex = grow(barsByIndex, instrument);
        if (barsByIndex[instrument] == null) {
            barsByIndex[instrument] = create(bars, name, "bars-");
        }
        if (entry.capacity() < raw.length) {
            entry = new UnsafeBuffer(new byte[2 * raw.length]);
        }
        entry.putBytes(0, raw.data, raw.offset, raw.length);
        add(barsByIndex[instrument], minute, entry, raw.length);
    }

    private static void add(final Sequence sequence, final long order, final UnsafeBuffer entry, final int size) {
        if (!sequence.append(order, entry, 0, size)) { // the usual case: it comes in order
            sequence.insert(order, entry, 0, size); // a late trade: copy-on-write into its place
        }
    }

    private Sequence create(final Map<String, Sequence> byInstrument, final String instrument,
                            final String prefix) {
        final Sequence sequence = new Sequence(prefix + instrument, CHUNK_SIZE, heap, mmap, evictions);
        byInstrument.put(instrument, sequence);
        return sequence;
    }

    private static Sequence[] grow(final Sequence[] sequences, final int index) {
        return index < sequences.length ? sequences : Arrays.copyOf(sequences, Math.max(index + 1, 2 * index));
    }
}
