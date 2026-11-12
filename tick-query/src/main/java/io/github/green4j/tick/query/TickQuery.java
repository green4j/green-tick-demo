package io.github.green4j.tick.query;

import com.epam.deltix.qsrv.hf.pub.ExchangeCodec;
import com.epam.deltix.qsrv.hf.pub.RawMessage;
import com.epam.deltix.qsrv.hf.pub.md.RecordClassDescriptor;
import com.epam.deltix.qsrv.hf.tickdb.pub.DXTickDB;
import com.epam.deltix.qsrv.hf.tickdb.pub.DXTickStream;
import com.epam.deltix.qsrv.hf.tickdb.pub.SelectionOptions;
import com.epam.deltix.qsrv.hf.tickdb.pub.TickCursor;
import io.github.green4j.d4m.sequence.Sequence;
import io.github.green4j.newa.lang.Life;
import io.github.green4j.newa.rest.BadRequestException;
import io.github.green4j.newa.rest.ChunkedJsonRestHandler;
import io.github.green4j.newa.rest.PathNotFoundException;
import io.github.green4j.newa.rest.RestApi;
import io.github.green4j.newa.rest.RestApiBuilder;
import io.github.green4j.newa.rest.RestContext;
import io.github.green4j.newa.rest.RestServer;
import io.github.green4j.newa.rest.handles.JsonHelp;
import io.github.green4j.newa.rest.handles.JsonJvmInfo;
import io.github.green4j.newa.rest.handles.JsonJvmThreadDump;
import io.github.green4j.newa.server.NettyServer;
import io.github.green4j.tick.schema.Bar;
import io.github.green4j.tick.schema.Instruments;
import io.github.green4j.tick.schema.Quote;
import io.github.green4j.tick.schema.Streams;
import io.github.green4j.tick.schema.Trade;

import java.io.File;
import java.time.LocalDate;

/**
 * The query service: accumulates the whole day from TimeBase and answers from memory. A trade by market and id
 * comes from d4m-kv; the trades and the bars of an instrument by time come from d4m-sequence. TimeBase is the
 * record; this is a fast view of it, which any restart rebuilds by reading the day from its start.
 */
public final class TickQuery {
    static final String HOST = System.getenv().getOrDefault("QUERY_HOST", "127.0.0.1");
    static final int PORT = Integer.parseInt(System.getenv().getOrDefault("QUERY_PORT", "8082"));
    static final String TIMEBASE = System.getenv().getOrDefault("TIMEBASE_URL", "dxtick://localhost:8011");
    static final long MEMORY = Long.parseLong(System.getenv().getOrDefault("QUERY_MEMORY_MB", "8")) << 20; // each
    static final File FOLDER = new File(System.getenv().getOrDefault("QUERY_FOLDER",
            new File(System.getProperty("java.io.tmpdir"), "tick-query").getPath()));

    private final RecordClassDescriptor tradeType;
    private final RecordClassDescriptor barType;
    private final Trades trades;
    private final History history;
    private final Codec<Trade> tradeCodec; // the writer's
    private final Codec<Bar> barCodec;
    private final Instruments instruments = new Instruments(); // COBX:ACME and TTNX:ACME are ACME

    TickQuery(final RecordClassDescriptor tradeType, final RecordClassDescriptor barType, final long memory,
                 final File folder) {
        this.tradeType = tradeType;
        this.barType = barType;
        this.trades = new Trades(tradeType, memory, new File(folder, "kv"));
        this.history = new History(memory, new File(folder, "sequences"));
        this.tradeCodec = new Codec<>(tradeType);
        this.barCodec = new Codec<>(barType);
    }

    /**
     * Keeps a message as it came from the raw cursor. Called by one thread.
     */
    void onMessage(final int entity, final RawMessage raw) {
        final int instrument = instruments.indexOf(entity, raw.getSymbol());
        final String name = instruments.name(instrument);
        if (raw.type.getName().equals(Trade.class.getName())) {
            final Trade trade = tradeCodec.decode(raw.data, raw.offset, raw.length);
            trades.add(raw, name, trade);
            history.addTrade(instrument, name, raw, trade.getExchangeTime());
        } else {
            history.addBar(instrument, name, raw, barCodec.decode(raw.data, raw.offset, raw.length).getMinute());
        }
    }

    RestApi api() {
        final RestApiBuilder api = new RestApiBuilder("TickQuery", "The day in memory", 1, "0.0.1");
        api.root().getJson("/jvm", new JsonJvmInfo()).withDescription("The JVM: memory, CPU, collectors.");
        api.root().getJson("/jvm/threads", new JsonJvmThreadDump()).withDescription("Every thread and its stack.");

        api.getJson("/markets/{market}/trades/{id}", (context, out) -> {
            final String market = context.pathParameters().valueRequired("market");
            final long id = context.pathParameters().valueRequiredAsLong("id");
            if (!trades.writeTo(ExchangeCodec.codeToLong(market), id, out)) {
                throw new PathNotFoundException(context.uri(), "No trade " + id + " on " + market);
            }
        }).withPathParameterDescriptions("market - e.g. COBX", "id - the trade id on that market");

        api.get("/instruments/{id}/trades", new ChunkedJsonRestHandler(context ->
                cursor(context, history.trades(context.pathParameters().valueRequired("id")), true)))
                .withPathParameterDescriptions("id - instrument id, e.g. ACME");

        api.get("/instruments/{id}/bars", new ChunkedJsonRestHandler(context ->
                cursor(context, history.bars(context.pathParameters().valueRequired("id")), false)))
                .withPathParameterDescriptions("id - instrument id, e.g. ACME");

        return api.buildWithHelp(JsonHelp.factory());
    }

    /**
     * {@code ?from=&to=}: exchange times in epoch milliseconds, both inclusive, the whole day by default.
     */
    private HistoryCursor cursor(final RestContext context, final Sequence sequence, final boolean ofTrades)
            throws PathNotFoundException, BadRequestException {
        if (sequence == null) {
            throw new PathNotFoundException(context.uri(), "No instrument " + context.pathParameters().value("id"));
        }
        final long from = context.queryParameters().valueAsLong("from", 0, 0);
        final long to = context.queryParameters().valueAsLong("to", 0, Long.MAX_VALUE);
        return new HistoryCursor(sequence, from, to, ofTrades, tradeType, barType);
    }

    public static void main(final String[] args) throws Exception {
        final LocalDate today = Streams.today();
        final DXTickDB db = Streams.connect(TIMEBASE);
        final DXTickStream ticks = Streams.getOrCreate(db, Streams.ticks(today), Trade.class, Quote.class);
        final DXTickStream bars = Streams.getOrCreate(db, Streams.bars(today), Bar.class);
        final TickQuery service = new TickQuery(typeOf(ticks, Trade.class), typeOf(bars, Bar.class),
                MEMORY, FOLDER);

        new Life().run(Life.all(
                () -> read(db, service, today, ticks, bars),
                () -> {
                    final NettyServer server = RestServer.start(service.api(), HOST, PORT);
                    System.out.printf("TickQuery on http://%s:%d/v1/help%n", HOST, server.port());
                    return server;
                }));
    }

    /**
     * Reads the trades and the bars of the day from its start, then live, with a raw cursor: the bytes as TimeBase
     * keeps them.
     */
    private static AutoCloseable read(final DXTickDB db, final TickQuery service, final LocalDate day,
                                      final DXTickStream... streams) {
        final TickCursor cursor = db.select(Streams.startOf(day), new SelectionOptions(true, true),
                new String[] {Trade.class.getName(), Bar.class.getName()}, streams);
        final Thread reader = new Thread(() -> {
            try {
                while (cursor.next()) {
                    service.onMessage(cursor.getCurrentEntityIndex(), (RawMessage) cursor.getMessage());
                }
            } catch (final RuntimeException closed) {
                // the cursor was closed on shutdown
            }
        }, "reader");
        reader.setDaemon(true);
        reader.start();
        return () -> {
            cursor.close();
            db.close();
        };
    }

    private static RecordClassDescriptor typeOf(final DXTickStream stream, final Class<?> type) {
        for (final RecordClassDescriptor descriptor : stream.getPolymorphicDescriptors()) {
            if (descriptor.getName().equals(type.getName())) {
                return descriptor;
            }
        }
        throw new IllegalStateException("No " + type.getName() + " in " + stream.getKey());
    }
}
