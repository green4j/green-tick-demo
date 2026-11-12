package io.github.green4j.tick.schema;

import com.epam.deltix.qsrv.hf.pub.md.Introspector;
import com.epam.deltix.qsrv.hf.pub.md.RecordClassDescriptor;
import com.epam.deltix.qsrv.hf.tickdb.pub.DXTickDB;
import com.epam.deltix.qsrv.hf.tickdb.pub.DXTickStream;
import com.epam.deltix.qsrv.hf.tickdb.pub.StreamOptions;
import com.epam.deltix.qsrv.hf.tickdb.pub.StreamScope;
import com.epam.deltix.qsrv.hf.tickdb.pub.TickDBFactory;
import com.epam.deltix.qsrv.hf.tickdb.pub.TickLoader;
import com.epam.deltix.timebase.messages.InstrumentMessage;

import java.time.LocalDate;
import java.time.ZoneOffset;

/**
 * The streams of a business date, and how to open them. They are the only way between the services.
 */
public final class Streams {
    private Streams() {
    }

    public static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    public static long startOf(final LocalDate day) {
        return day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
    }

    /**
     * The raw stream: the trades and quotes of both markets, as the data connectors write them.
     */
    public static String ticks(final LocalDate day) {
        return "ticks-" + day;
    }

    /**
     * The consolidated quotes, as the aggregator writes them.
     */
    public static String bbo(final LocalDate day) {
        return "bbo-" + day;
    }

    /**
     * The one-minute trade bars, as the aggregator releases them.
     */
    public static String bars(final LocalDate day) {
        return "bars-" + day;
    }

    public static DXTickDB connect(final String url) {
        final DXTickDB db = TickDBFactory.createFromUrl(url);
        db.open(false);
        return db;
    }

    public static DXTickStream getOrCreate(final DXTickDB db, final String key, final Class<?>... types) {
        final DXTickStream stream = db.getStream(key);
        if (stream != null) {
            return stream;
        }
        final RecordClassDescriptor[] descriptors = new RecordClassDescriptor[types.length];
        for (int i = 0; i < types.length; i++) {
            descriptors[i] = descriptor(types[i]);
        }
        try {
            return db.createStream(key, StreamOptions.polymorphic(StreamScope.DURABLE, key, key,
                    StreamOptions.MAX_DISTRIBUTION, descriptors));
        } catch (final RuntimeException e) {
            final DXTickStream created = db.getStream(key); // another service has just created it
            if (created == null) {
                throw e;
            }
            return created;
        }
    }

    @SuppressWarnings("unchecked") // the client returns a raw loader
    public static TickLoader<InstrumentMessage> loader(final DXTickStream stream) {
        return stream.createLoader();
    }

    /**
     * The TimeBase description of a message class: what its codecs are built from.
     */
    public static RecordClassDescriptor descriptor(final Class<?> type) {
        try {
            return Introspector.createEmptyMessageIntrospector().introspectRecordClass(type);
        } catch (final Introspector.IntrospectionException e) {
            throw new IllegalStateException(e);
        }
    }
}
