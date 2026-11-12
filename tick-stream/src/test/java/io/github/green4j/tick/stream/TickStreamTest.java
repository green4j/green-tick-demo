package io.github.green4j.tick.stream;

import com.epam.deltix.dfp.Decimal64Utils;
import com.epam.deltix.qsrv.hf.pub.ExchangeCodec;
import io.github.green4j.newa.server.NettyServer;
import io.github.green4j.tick.schema.Bar;
import io.github.green4j.tick.schema.ConsolidatedQuote;
import io.github.green4j.tick.schema.Trade;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TickStreamTest {
    private final InstrumentChannel channel = new InstrumentChannel();
    private final BlockingQueue<String> received = new LinkedBlockingQueue<>();
    private NettyServer server;
    private HttpClient client;
    private WebSocket socket;

    @BeforeEach
    void start() throws Exception {
        channel.start();
        server = TickStream.start(channel, "127.0.0.1", 0);
        client = HttpClient.newHttpClient();
        socket = client.newWebSocketBuilder()
                .buildAsync(URI.create("ws://127.0.0.1:" + server.port() + "/ws/v1"), new Collector())
                .get(5, TimeUnit.SECONDS);
    }

    @AfterEach
    void stop() throws Exception {
        socket.abort();
        client.close();
        server.close();
        channel.close();
    }

    @Test
    void aSubscriberGetsTheSnapshotThenTheUpdates() throws Exception {
        TickStream.onMessage(channel, "ACME", quote("ACME", 10122, "TTNX", 10130, "COBX", 1_000));
        TickStream.onMessage(channel, "ACME", bar("ACME", 60_000));

        subscribe("ACME");
        assertEquals("{\"type\":\"quote\",\"instrument\":\"ACME\",\"bid\":\"101.22\",\"bidMarket\":\"TTNX\","
                + "\"ask\":\"101.30\",\"askMarket\":\"COBX\",\"spread\":\"0.08\",\"time\":1000}", next());
        assertEquals("{\"type\":\"bar\",\"instrument\":\"ACME\",\"minute\":60000,\"open\":\"101.25\","
                + "\"high\":\"101.40\",\"low\":\"101.10\",\"close\":\"101.40\",\"volume\":350,\"trades\":3}", next());

        TickStream.onMessage(channel, "BOLT", trade("COBX:BOLT", 1, 0));
        TickStream.onMessage(channel, "ACME", trade("COBX:ACME", 7, Trade.LATE_ARRIVAL));
        assertEquals("{\"type\":\"trade\",\"instrument\":\"ACME\",\"market\":\"COBX\",\"id\":7,\"price\":\"101.25\","
                + "\"size\":100,\"time\":2000,\"flags\":[\"LATE_ARRIVAL\"]}", next());
        assertNull(received.poll(200, TimeUnit.MILLISECONDS)); // nothing of BOLT
    }

    @Test
    void theJvmIsShownOnTheSamePort() throws Exception {
        final String jvm = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + "/jvm"))
                .build(), HttpResponse.BodyHandlers.ofString()).body();

        assertTrue(jvm.contains("\"heap\""), jvm);
    }

    private void subscribe(final String instrument) throws Exception {
        socket.sendText("{\"subscribe\":[\"" + instrument + "\"]}", true).get(5, TimeUnit.SECONDS);
        for (int i = 0; i < 100 && !subscribed(instrument); i++) {
            Thread.sleep(20);
        }
    }

    private boolean subscribed(final String instrument) {
        final InstrumentChannel.Instrument subscriptions = channel.getEntitySubscriptions(instrument);
        return subscriptions != null && subscriptions.numberOfSubscribedSessions() == 1;
    }

    private String next() throws InterruptedException {
        return received.poll(5, TimeUnit.SECONDS);
    }

    private static ConsolidatedQuote quote(final String instrument, final long bid, final String bidMarket,
                                           final long ask, final String askMarket, final long time) {
        final ConsolidatedQuote q = new ConsolidatedQuote();
        q.setSymbol(instrument);
        q.setBid(cents(bid));
        q.setBidMarket(ExchangeCodec.codeToLong(bidMarket));
        q.setAsk(cents(ask));
        q.setAskMarket(ExchangeCodec.codeToLong(askMarket));
        q.setSpread(cents(ask - bid));
        q.setExchangeTime(time);
        return q;
    }

    private static Bar bar(final String instrument, final long minute) {
        final Bar b = new Bar();
        b.setSymbol(instrument);
        b.setMinute(minute);
        b.setOpen(cents(10125));
        b.setHigh(cents(10140));
        b.setLow(cents(10110));
        b.setClose(cents(10140));
        b.setVolume(350);
        b.setTrades(3);
        return b;
    }

    private static Trade trade(final String symbol, final long id, final int flags) {
        final Trade t = new Trade();
        t.setSymbol(symbol);
        t.setMarket(ExchangeCodec.codeToLong("COBX"));
        t.setId(id);
        t.setPrice(cents(10125));
        t.setSize(100);
        t.setExchangeTime(2_000);
        t.setFlags(flags);
        return t;
    }

    private final class Collector implements WebSocket.Listener {
        private final StringBuilder text = new StringBuilder();

        @Override
        public CompletionStage<?> onText(final WebSocket webSocket, final CharSequence data, final boolean last) {
            text.append(data);
            if (last) {
                received.add(text.toString());
                text.setLength(0);
            }
            webSocket.request(1);
            return null;
        }
    }

    private static long cents(final long value) {
        return Decimal64Utils.fromFixedPoint(value, 2);
    }
}
