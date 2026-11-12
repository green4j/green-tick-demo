package io.github.green4j.tick.query;

import com.epam.deltix.qsrv.hf.pub.md.RecordClassDescriptor;
import io.github.green4j.d4m.common.AtomicBuffer;
import io.github.green4j.d4m.common.UnsafeBuffer;
import io.github.green4j.d4m.sequence.EntryConsumer;
import io.github.green4j.d4m.sequence.ForwardCursor;
import io.github.green4j.d4m.sequence.Sequence;
import io.github.green4j.jelly.JsonGenerator;
import io.github.green4j.newa.rest.ChunkedJsonRestHandle;
import io.github.green4j.tick.schema.Bar;
import io.github.green4j.tick.schema.Trade;

/**
 * A d4m cursor over a sequence, read into a chunked response: newa asks for the next piece while the client takes
 * them, and the cursor writes up to {@link #BATCH} entries into it. A response never holds the whole day.
 */
final class HistoryCursor implements ChunkedJsonRestHandle.Cursor, EntryConsumer {
    private static final int BATCH = 256;
    private static final ThreadLocal<Decoders> DECODERS = new ThreadLocal<>();

    private final ForwardCursor cursor;
    private final long to;
    private final boolean trades;
    private final Decoders decoders;
    private JsonGenerator out;
    private boolean started;

    HistoryCursor(final Sequence sequence, final long from, final long to, final boolean trades,
                  final RecordClassDescriptor tradeType, final RecordClassDescriptor barType) {
        this.cursor = new ForwardCursor(sequence);
        this.cursor.seekTo(from);
        this.to = to;
        this.trades = trades;
        Decoders d = DECODERS.get();
        if (d == null) {
            d = new Decoders(tradeType, barType);
            DECODERS.set(d);
        }
        this.decoders = d;
    }

    @Override
    public boolean writeNext(final JsonGenerator output) {
        if (!started) {
            started = true;
            output.startArray(); // left open: newa ends the document
        }
        out = output;
        return cursor.nextUntil(BATCH, to, this) == BATCH;
    }

    @Override
    public void onEntry(final Sequence owner, final long order, final AtomicBuffer buffer, final int offset,
                        final int size) {
        final byte[] bytes = decoders.bytes(size);
        buffer.getBytes(offset, bytes, 0, size); // from the heap or a file
        if (trades) {
            decoders.received.wrap(bytes);
            final Trade trade = decoders.trades.decode(bytes, History.RECEIVED_SIZE, size - History.RECEIVED_SIZE);
            Json.trade(out, trade, null, decoders.received.getLong(0));
        } else {
            Json.bar(out, decoders.bars.decode(bytes, 0, size));
        }
    }

    @Override
    public void close() {
        cursor.close();
    }

    /**
     * The codecs and the buffer of a thread which answers queries.
     */
    private static final class Decoders {
        final Codec<Trade> trades;
        final Codec<Bar> bars;
        final UnsafeBuffer received = new UnsafeBuffer(new byte[0]);
        private byte[] bytes = new byte[256];

        Decoders(final RecordClassDescriptor tradeType, final RecordClassDescriptor barType) {
            trades = new Codec<>(tradeType);
            bars = new Codec<>(barType);
        }

        byte[] bytes(final int size) {
            if (bytes.length < size) {
                bytes = new byte[2 * size];
            }
            return bytes;
        }
    }
}
