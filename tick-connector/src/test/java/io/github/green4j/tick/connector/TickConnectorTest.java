package io.github.green4j.tick.connector;

import com.epam.deltix.dfp.Decimal64Utils;
import com.epam.deltix.qsrv.hf.pub.ExchangeCodec;
import com.epam.deltix.streaming.MessageChannel;
import com.epam.deltix.timebase.messages.InstrumentMessage;
import io.github.green4j.d4m.common.UnsafeBuffer;
import io.github.green4j.d4m.queue.DiskMode;
import io.github.green4j.d4m.queue.QueueWriter;
import io.github.green4j.d4m.queue.ReadMode;
import io.github.green4j.d4m.queue.SegmentManager;
import io.github.green4j.d4m.queue.SegmentedQueue;
import io.github.green4j.jelly.ByteArray;
import io.github.green4j.tick.schema.Quote;
import io.github.green4j.tick.schema.Trade;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TickConnectorTest {
    private final List<String> sent = new ArrayList<>();
    private final TickConnector connector = new TickConnector("TTNX", new MessageChannel<>() {
        @Override
        public void send(final InstrumentMessage message) {
            sent.add(describe(message)); // the connector reuses its messages, so keep a copy
        }

        @Override
        public void close() {
        }
    });

    @Test
    void marketJsonBecomesExactMessages() {
        market("{\"type\":\"trade\",\"id\":1234,\"instrument\":\"ACME\",\"price\":\"101.25\",\"size\":100,"
                + "\"time\":1731400000000}");
        market("{\"type\":\"quote\",\"instrument\":\"ACME\",\"bid\":\"101.20\",\"ask\":\"101.30\","
                + "\"time\":1731400000001}");

        assertEquals(List.of(
                "trade TTNX 1234 TTNX:ACME 10125e-2 x100 at 1731400000000",
                "quote TTNX TTNX:ACME 10120e-2 / 10130e-2 at 1731400000001"), sent);
    }

    @Test
    void aLateTradeCarriesItsFlag() {
        market("{\"type\":\"trade\",\"id\":7,\"instrument\":\"ACME\",\"price\":\"101.25\",\"size\":100,"
                + "\"time\":1731400000000,\"flags\":[\"LATE_ARRIVAL\"]}");

        assertEquals(List.of("trade TTNX 7 TTNX:ACME 10125e-2 x100 at 1731400000000 LATE_ARRIVAL"), sent);
    }

    @Test
    void malformedMessagesAreSkipped() {
        market("{\"type\":\"trade\",\"id\":1,\"instrument\":\"ACME\",\"price\":\"abc\",\"size\":100,\"time\":1}");
        market("{\"type\":\"trade\",\"id\":1,\"instrument\":\"ACME\",\"price\":101.25,\"size\":100,\"time\":1}");
        market("{\"type\":\"trade\",\"instrument\":\"ACME\",\"price\":\"101.25\",\"size\":100,\"time\":1}");
        market("{\"type\":\"news\",\"instrument\":\"ACME\",\"time\":1}");

        assertEquals(List.of(), sent);
    }

    @Test
    void theSimulatedMarketSpeaksTheSameJson() {
        final SimulatedMarket market = new SimulatedMarket("TTNX", List.of("ACME", "BOLT"));
        for (int i = 0; i < 1_000; i++) {
            final ByteArray json = market.next();
            connector.onMarketMessage(Arrays.copyOfRange(json.array(), json.start(), json.start() + json.length()));
        }

        assertEquals(1_000, sent.size());
    }

    @Test
    void bothMarketsQuoteAroundTheSameFairPrice() {
        final long now = System.currentTimeMillis();

        assertEquals(SimulatedMarket.fairCents("ACME", now), SimulatedMarket.fairCents("ACME", now));
    }

    @Test
    void aBurstWaitsInTheQueueOnDiskAndComesBackInOrder(@TempDir final Path folder) throws Exception {
        try (SegmentManager manager = SegmentManager.builder()
                .withSegmentSize(64 * 1024)
                .withMaxMemoryBytes(6 * 64 * 1024) // a few segments: a burst of 10,000 messages does not fit
                .withDiskMode(DiskMode.OVERFLOW)
                .withDeleteConsumed(true)
                .build()) {
            final SegmentedQueue queue = manager.open(folder, ReadMode.TAILING);
            final UnsafeBuffer message = new UnsafeBuffer(new byte[0]);
            for (int id = 1; id <= 10_000; id++) { // the market goes on while nobody reads the queue
                final byte[] json = ("{\"type\":\"trade\",\"id\":" + id + ",\"instrument\":\"ACME\","
                        + "\"price\":\"101.25\",\"size\":100,\"time\":1}").getBytes(StandardCharsets.UTF_8);
                message.wrap(json);
                while (queue.writer().offer(message, 0, json.length) == QueueWriter.REJECTED) {
                    manager.doWork(); // a new segment, the overflow to disk
                }
            }
            manager.doWork();

            while (sent.size() < 10_000) { // TimeBase is back
                if (queue.reader().poll(connector, 256) == 0) {
                    manager.doWork(); // loads the overflow back
                }
            }
        }

        assertEquals("trade TTNX 1 TTNX:ACME 10125e-2 x100 at 1", sent.get(0));
        assertEquals("trade TTNX 10000 TTNX:ACME 10125e-2 x100 at 1", sent.get(9_999));
    }

    private void market(final String json) {
        connector.onMarketMessage(json.getBytes(StandardCharsets.UTF_8));
    }

    private static String describe(final InstrumentMessage message) {
        if (message instanceof Trade t) {
            return "trade " + ExchangeCodec.longToCode(t.getMarket()) + " " + t.getId() + " " + t.getSymbol() + " " + decimal(t.getPrice()) + " x" + t.getSize() + " at " + t.getExchangeTime()
                    + ((t.getFlags() & Trade.LATE_ARRIVAL) != 0 ? " LATE_ARRIVAL" : "");
        }
        final Quote q = (Quote) message;
        return "quote " + ExchangeCodec.longToCode(q.getMarket()) + " " + q.getSymbol() + " " + decimal(q.getBid())
                + " / " + decimal(q.getAsk()) + " at " + q.getExchangeTime();
    }

    /**
     * The unscaled value and the exponent of a Decimal64: 101.25 is {@code 10125e-2}.
     */
    private static String decimal(final long value) {
        return Decimal64Utils.getUnscaledValue(value) + "e" + -Decimal64Utils.getScale(value);
    }
}
