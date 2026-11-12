package io.github.green4j.tick.stream;

import com.epam.deltix.qsrv.hf.tickdb.pub.DXTickDB;
import com.epam.deltix.qsrv.hf.tickdb.pub.SelectionOptions;
import com.epam.deltix.qsrv.hf.tickdb.pub.TickCursor;
import com.epam.deltix.timebase.messages.InstrumentMessage;
import io.github.green4j.newa.lang.Life;
import io.github.green4j.newa.lang.StdErrChannelErrorHandler;
import io.github.green4j.newa.rest.JsonErrorHandler;
import io.github.green4j.newa.rest.RestApi;
import io.github.green4j.newa.rest.RestApiBuilder;
import io.github.green4j.newa.rest.RestApiHandler;
import io.github.green4j.newa.rest.handles.JsonJvmInfo;
import io.github.green4j.newa.rest.handles.JsonJvmThreadDump;
import io.github.green4j.newa.server.NettyServer;
import io.github.green4j.newa.websocket.WholeTextReceiver;
import io.github.green4j.newa.websocket.WsApi;
import io.github.green4j.newa.websocket.WsServer;
import io.github.green4j.newa.websocket.subscriptions.SubscriptionWsApiBuilder;
import io.github.green4j.tick.schema.Bar;
import io.github.green4j.tick.schema.ConsolidatedQuote;
import io.github.green4j.tick.schema.Instruments;
import io.github.green4j.tick.schema.Quote;
import io.github.green4j.tick.schema.Streams;
import io.github.green4j.tick.schema.Trade;

import java.time.LocalDate;

/**
 * The live service: reads the aggregator's streams and the trades from TimeBase and sends them over WebSocket to
 * the subscribers of each instrument, a snapshot first, then every update in order. It computes nothing.
 */
public final class TickStream {
    static final String HOST = System.getenv().getOrDefault("STREAM_HOST", "127.0.0.1");
    static final int PORT = Integer.parseInt(System.getenv().getOrDefault("STREAM_PORT", "8081"));
    static final String TIMEBASE = System.getenv().getOrDefault("TIMEBASE_URL", "dxtick://localhost:8011");
    static final long CATCH_UP_MS = 70_000; // the last minute: the latest quote and bar of every instrument

    private TickStream() {
    }

    public static WsApi api(final InstrumentChannel channel) {
        return new SubscriptionWsApiBuilder(1)
                .withPathPrefix("ws")
                .withTextReceiver(new WholeTextReceiver(4096, new Commands(channel)))
                .withSkipOnBackPressure() // a client which cannot keep up skips, then gets the snapshots again
                .build();
    }

    /**
     * The WebSocket and, on the same port, the operator's endpoints: {@code /jvm} and {@code /jvm/threads}.
     */
    public static NettyServer start(final InstrumentChannel channel, final String host, final int port)
            throws InterruptedException {
        final RestApiBuilder ops = new RestApiBuilder("TickStream", "Live trades, quotes and bars", 1, "0.0.1");
        ops.root().getJson("/jvm", new JsonJvmInfo()).withDescription("The JVM: memory, CPU, collectors.");
        ops.root().getJson("/jvm/threads", new JsonJvmThreadDump()).withDescription("Every thread and its stack.");
        final RestApi http = ops.build();
        return WsServer.of(api(channel))
                .withHandler(() -> new RestApiHandler(http, new JsonErrorHandler(), new StdErrChannelErrorHandler()))
                .start(host, port);
    }

    /**
     * Sends a message to the subscribers of its instrument.
     *
     * @param name the instrument: a trade comes as {@code COBX:ACME} and goes out as {@code ACME}
     */
    static void onMessage(final InstrumentChannel channel, final String name, final InstrumentMessage message) {
        message.setSymbol(name);
        final InstrumentChannel.Instrument instrument = channel.getOrCreateEntitySubscriptions(name);
        if (message instanceof ConsolidatedQuote quote) {
            instrument.publishQuote(Frames.quote(quote));
        } else if (message instanceof Bar bar) {
            instrument.publishBar(Frames.bar(bar));
        } else if (message instanceof Trade trade) {
            instrument.publishTrade(Frames.trade(trade));
        }
    }

    public static void main(final String[] args) throws Exception {
        final InstrumentChannel channel = new InstrumentChannel();
        channel.start();
        new Life().run(Life.all(
                () -> read(channel),
                () -> {
                    final NettyServer server = start(channel, HOST, PORT);
                    System.out.printf("TickStream on ws://%s:%d/ws/v1%n", HOST, server.port());
                    return server;
                },
                () -> channel));
    }

    /**
     * Reads the trades, the consolidated quotes and the bars of today, merged by time, on a thread of its own.
     */
    private static AutoCloseable read(final InstrumentChannel channel) {
        final LocalDate today = Streams.today();
        final DXTickDB db = Streams.connect(TIMEBASE);
        final TickCursor cursor = db.select(System.currentTimeMillis() - CATCH_UP_MS,
                new SelectionOptions(false, true),
                new String[] {Trade.class.getName(), ConsolidatedQuote.class.getName(), Bar.class.getName()},
                Streams.getOrCreate(db, Streams.ticks(today), Trade.class, Quote.class),
                Streams.getOrCreate(db, Streams.bbo(today), ConsolidatedQuote.class),
                Streams.getOrCreate(db, Streams.bars(today), Bar.class));
        final Instruments instruments = new Instruments();
        final Thread reader = new Thread(() -> {
            try {
                while (cursor.next()) {
                    final InstrumentMessage message = cursor.getMessage();
                    onMessage(channel, instruments.nameOf(cursor.getCurrentEntityIndex(), message.getSymbol()),
                            message);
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
}
