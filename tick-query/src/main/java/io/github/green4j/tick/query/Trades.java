package io.github.green4j.tick.query;

import com.epam.deltix.qsrv.hf.pub.RawMessage;
import com.epam.deltix.qsrv.hf.pub.md.RecordClassDescriptor;
import io.github.green4j.d4m.common.UnsafeBuffer;
import io.github.green4j.d4m.kv.ByteArrayValueConsumer;
import io.github.green4j.d4m.kv.KeyValueStorage;
import io.github.green4j.jelly.JsonGenerator;
import io.github.green4j.tick.schema.Trade;

import java.io.File;

/**
 * Every trade of the day in d4m-kv, by market and id, beyond the heap: the hot part in memory, the rest in
 * memory-mapped files. A trade is kept as TimeBase wrote it, its raw bytes after the receive time and the
 * instrument, and decoded with a TimeBase codec only when it is asked for.
 */
final class Trades {
    private static final int KEY_SIZE = 16; // market, id
    private static final int RECEIVED = 0;
    private static final int INSTRUMENT = 8; // its length, then its characters

    private final KeyValueStorage storage;

    // the writer's: the one thread which reads the stream
    private final UnsafeBuffer key = new UnsafeBuffer(new byte[KEY_SIZE]);
    private UnsafeBuffer value = new UnsafeBuffer(new byte[256]);

    private final ThreadLocal<Reader> readers;

    Trades(final RecordClassDescriptor type, final long memory, final File folder) {
        this.storage = KeyValueStorage.builder()
                .withTotalMainMemory(memory) // the hot part, on the heap
                .withRingSize(2)
                .withMmapFileSize(16 * 1024 * 1024) // a file is created when the hot part spills
                .withPrepareMmapFilesOnStart(false)
                .withMemoryMappedFilesFolder(folder)
                .build();
        this.readers = ThreadLocal.withInitial(() -> new Reader(type));
    }

    /**
     * Keeps a trade as it came from a raw cursor. Called by one thread.
     *
     * @param instrument the instrument of the trade, without its market
     * @param trade      the trade decoded, for its key
     */
    void add(final RawMessage raw, final CharSequence instrument, final Trade trade) {
        key.putLong(0, trade.getMarket());
        key.putLong(8, trade.getId());

        final int bytesAt = INSTRUMENT + 1 + instrument.length();
        if (value.capacity() < bytesAt + raw.length) {
            value = new UnsafeBuffer(new byte[2 * (bytesAt + raw.length)]);
        }
        value.putLong(RECEIVED, raw.getTimeStampMs());
        value.putByte(INSTRUMENT, (byte) instrument.length());
        for (int i = 0; i < instrument.length(); i++) {
            value.putByte(INSTRUMENT + 1 + i, (byte) instrument.charAt(i));
        }
        value.putBytes(bytesAt, raw.data, raw.offset, raw.length);
        storage.put(key, 0, KEY_SIZE, value, 0, bytesAt + raw.length);
    }

    /**
     * Writes the trade as JSON.
     *
     * @return {@code false} if there is no such trade
     */
    boolean writeTo(final long market, final long id, final JsonGenerator out) {
        final Reader reader = readers.get();
        reader.key.putLong(0, market);
        reader.key.putLong(8, id);
        if (!storage.get(reader.key, 0, KEY_SIZE, reader.value)) {
            return false;
        }
        final byte[] bytes = reader.value.array();
        final int length = bytes[INSTRUMENT];
        final int bytesAt = INSTRUMENT + 1 + length;
        final Trade trade = reader.codec.decode(bytes, bytesAt, reader.value.valueSize() - bytesAt);

        reader.instrument.setLength(0);
        for (int i = 0; i < length; i++) {
            reader.instrument.append((char) bytes[INSTRUMENT + 1 + i]);
        }
        reader.bytes.wrap(bytes);
        Json.trade(out, trade, reader.instrument, reader.bytes.getLong(RECEIVED));
        return true;
    }

    /**
     * What a thread which answers queries reads with.
     */
    private static final class Reader {
        final UnsafeBuffer key = new UnsafeBuffer(new byte[KEY_SIZE]);
        final ByteArrayValueConsumer value = new ByteArrayValueConsumer();
        final UnsafeBuffer bytes = new UnsafeBuffer(new byte[0]);
        final StringBuilder instrument = new StringBuilder();
        final Codec<Trade> codec;

        Reader(final RecordClassDescriptor type) {
            codec = new Codec<>(type);
        }
    }
}
