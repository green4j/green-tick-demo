package io.github.green4j.tick.query;

import com.epam.deltix.dfp.Decimal64Utils;
import com.epam.deltix.qsrv.hf.pub.ExchangeCodec;
import com.epam.deltix.qsrv.hf.pub.RawMessage;
import com.epam.deltix.qsrv.hf.pub.TypeLoaderImpl;
import com.epam.deltix.qsrv.hf.pub.codec.CodecFactory;
import com.epam.deltix.qsrv.hf.pub.codec.FixedBoundEncoder;
import com.epam.deltix.qsrv.hf.pub.md.RecordClassDescriptor;
import com.epam.deltix.timebase.messages.InstrumentMessage;
import com.epam.deltix.util.memory.MemoryDataOutput;
import io.github.green4j.newa.rest.RestServer;
import io.github.green4j.newa.server.NettyServer;
import io.github.green4j.tick.schema.Bar;
import io.github.green4j.tick.schema.Instruments;
import io.github.green4j.tick.schema.Streams;
import io.github.green4j.tick.schema.Trade;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TickQueryTest {
    private static final RecordClassDescriptor TRADE = Streams.descriptor(Trade.class);
    private static final RecordClassDescriptor BAR = Streams.descriptor(Bar.class);
    private static final TypeLoaderImpl TYPES = new TypeLoaderImpl(TickQueryTest.class.getClassLoader());
    private static final FixedBoundEncoder TRADES = CodecFactory.COMPILED.createFixedBoundEncoder(TYPES, TRADE);
    private static final FixedBoundEncoder BARS = CodecFactory.COMPILED.createFixedBoundEncoder(TYPES, BAR);

    @TempDir
    File folder;

    private final Map<String, Integer> entities = new HashMap<>(); // a symbol's index, as a cursor gives it
    private TickQuery service;
    private NettyServer server;
    private HttpClient client;

    @BeforeEach
    void start() throws Exception {
        service = new TickQuery(TRADE, BAR, 1 << 20, folder);
        server = RestServer.start(service.api(), "127.0.0.1", 0);
        client = HttpClient.newHttpClient();
    }

    @AfterEach
    void stop() throws Exception {
        client.close();
        server.close();
    }

    @Test
    void aTradeIsFoundByMarketAndId() throws Exception {
        trade("ACME", "COBX", 1234, 10125, 1_000, 1_100, 0);
        trade("BOLT", "TTNX", 1234, 9930, 2_000, 2_900, Trade.LATE_ARRIVAL); // the same id, another market

        assertEquals("{\"market\":\"COBX\",\"id\":1234,\"instrument\":\"ACME\",\"price\":\"101.25\",\"size\":100,"
                + "\"time\":1000,\"received\":1100}", get("/v1/markets/COBX/trades/1234").body());
        assertEquals("{\"market\":\"TTNX\",\"id\":1234,\"instrument\":\"BOLT\",\"price\":\"99.30\",\"size\":100,"
                + "\"time\":2000,\"received\":2900,\"flags\":[\"LATE_ARRIVAL\"]}",
                get("/v1/markets/TTNX/trades/1234").body());
        assertEquals(404, get("/v1/markets/COBX/trades/1").statusCode());
    }

    @Test
    void theTradesOfAnInstrumentComeInExchangeTimeOrder() throws Exception {
        trade("ACME", "COBX", 1, 10100, 1_000, 1_000, 0);
        trade("ACME", "TTNX", 2, 10200, 3_000, 3_000, 0);
        trade("ACME", "COBX", 3, 10150, 2_000, 3_500, Trade.LATE_ARRIVAL); // inserted in its place

        assertEquals("[" + json("COBX", 1, "101.00", 1_000, 1_000, "") + ","
                        + json("COBX", 3, "101.50", 2_000, 3_500, ",\"flags\":[\"LATE_ARRIVAL\"]") + ","
                        + json("TTNX", 2, "102.00", 3_000, 3_000, "") + "]",
                get("/v1/instruments/ACME/trades").body());
        assertEquals("[" + json("COBX", 3, "101.50", 2_000, 3_500, ",\"flags\":[\"LATE_ARRIVAL\"]") + ","
                        + json("TTNX", 2, "102.00", 3_000, 3_000, "") + "]",
                get("/v1/instruments/ACME/trades?from=1500&to=3000").body());
    }

    @Test
    void theBarsOfAnInstrument() throws Exception {
        bar("ACME", 60_000, 10100);
        bar("ACME", 120_000, 10200);

        assertEquals("[{\"minute\":120000,\"open\":\"102.00\",\"high\":\"102.00\",\"low\":\"102.00\","
                + "\"close\":\"102.00\",\"volume\":100,\"trades\":1}]",
                get("/v1/instruments/ACME/bars?from=100000").body());
    }

    @Test
    void anUnknownInstrumentIsNotFound() throws Exception {
        assertEquals(404, get("/v1/instruments/NOPE/trades").statusCode());
    }

    @Test
    void theWholeDayGoesFromTheHeapToTheFilesAndBackInPieces() throws Exception {
        for (int id = 1; id <= 50_000; id++) { // much more than the 1 MB in memory, and many response pieces
            trade("ACME", "COBX", id, 10000 + id % 100, id, id, 0);
        }

        assertEquals(200, get("/v1/markets/COBX/trades/1").statusCode()); // the oldest, on a file by now
        final String all = get("/v1/instruments/ACME/trades").body();
        assertEquals(50_000, all.split("\"id\":").length - 1);
    }

    private void trade(final String instrument, final String market, final long id,
                       final long price, final long time, final long received, final int flags) {
        final Trade trade = new Trade();
        trade.setMarket(ExchangeCodec.codeToLong(market));
        trade.setId(id);
        trade.setPrice(cents(price));
        trade.setSize(100);
        trade.setExchangeTime(time);
        trade.setFlags(flags);
        final String symbol = market + Instruments.SEPARATOR + instrument; // as the data connector writes it
        service.onMessage(entityOf(symbol), raw(TRADES, TRADE, trade, symbol, received));
    }

    private void bar(final String instrument, final long minute, final long price) {
        final Bar bar = new Bar();
        bar.setMinute(minute);
        bar.setOpen(cents(price));
        bar.setHigh(cents(price));
        bar.setLow(cents(price));
        bar.setClose(cents(price));
        bar.setVolume(100);
        bar.setTrades(1);
        service.onMessage(entityOf(instrument), raw(BARS, BAR, bar, instrument, minute));
    }

    private int entityOf(final String symbol) {
        return entities.computeIfAbsent(symbol, s -> entities.size());
    }

    /**
     * A message as a raw cursor gives it: the bytes TimeBase encoded it into.
     */
    private static RawMessage raw(final FixedBoundEncoder encoder, final RecordClassDescriptor type,
                                  final InstrumentMessage message, final String symbol, final long received) {
        final MemoryDataOutput out = new MemoryDataOutput();
        encoder.encode(message, out);
        final RawMessage raw = new RawMessage(type);
        raw.setSymbol(symbol);
        raw.setTimeStampMs(received);
        raw.setBytes(out.getBuffer(), 0, out.getSize());
        return raw;
    }

    private static String json(final String market, final long id, final String price, final long time,
                               final long received, final String flags) {
        return "{\"market\":\"" + market + "\",\"id\":" + id + ",\"price\":\"" + price + "\",\"size\":100,\"time\":"
                + time + ",\"received\":" + received + flags + "}";
    }

    private HttpResponse<String> get(final String path) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + path)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static long cents(final long value) {
        return Decimal64Utils.fromFixedPoint(value, 2);
    }
}
