package io.github.green4j.tick.connector;

import com.epam.deltix.dfp.Decimal;
import com.epam.deltix.dfp.Decimal64Utils;
import com.epam.deltix.qsrv.hf.pub.ExchangeCodec;
import com.epam.deltix.qsrv.hf.tickdb.pub.DXTickDB;
import com.epam.deltix.qsrv.hf.tickdb.pub.TickLoader;
import com.epam.deltix.streaming.MessageChannel;
import com.epam.deltix.timebase.messages.InstrumentMessage;
import io.github.green4j.d4m.common.AtomicBuffer;
import io.github.green4j.d4m.common.UnsafeBuffer;
import io.github.green4j.d4m.queue.DiskMode;
import io.github.green4j.d4m.queue.MessageHandler;
import io.github.green4j.d4m.queue.QueueWriter;
import io.github.green4j.d4m.queue.ReadMode;
import io.github.green4j.d4m.queue.SegmentManager;
import io.github.green4j.d4m.queue.SegmentedQueue;
import io.github.green4j.jelly.ByteArray;
import io.github.green4j.jelly.ByteSequence;
import io.github.green4j.jelly.JsonNumber;
import io.github.green4j.jelly.JsonParser;
import io.github.green4j.jelly.JsonParserListenerAdapter;
import io.github.green4j.jelly.MutableJsonNumber;
import io.github.green4j.jelly.Utf8JsonParser;
import io.github.green4j.jelly.simple.JsonArray;
import io.github.green4j.jelly.simple.JsonValueParser;
import io.github.green4j.tick.schema.Instruments;
import io.github.green4j.tick.schema.LiveSetting;
import io.github.green4j.tick.schema.Quote;
import io.github.green4j.tick.schema.Streams;
import io.github.green4j.tick.schema.Trade;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.locks.LockSupport;

/**
 * The data connector of one market: reads the market's JSON with green-jelly and writes its trades and quotes to
 * the raw day stream. Here a {@link SimulatedMarket} stands in for the real one. Nothing is allocated per
 * message: one parser, one listener and one message of each type, reused.
 * <p>
 * The market does not wait for anyone, and TimeBase writes at its own pace. A d4m-queue is between them: a burst
 * TimeBase cannot write at once waits in off-heap segments, on disk if it overflows, and the market is read on.
 * <p>
 * The rate of the simulated market follows {@code ticks/config/rate} in discas, live.
 */
public final class TickConnector implements MessageHandler {
    static final String MARKET = System.getenv().getOrDefault("MARKET", "COBX");
    static final int RATE = Integer.parseInt(System.getenv().getOrDefault("RATE", "20")); // messages a second
    private static volatile int rate = RATE; // live: ticks/config/rate in discas
    static final String METADATA = System.getenv().getOrDefault("META_URL", "http://127.0.0.1:8080");
    static final String TIMEBASE = System.getenv().getOrDefault("TIMEBASE_URL", "dxtick://localhost:8011");
    static final long QUEUE_MEMORY = Long.parseLong(System.getenv().getOrDefault("QUEUE_MEMORY_MB", "16")) << 20;
    static final Path QUEUE_FOLDER = Path.of(System.getenv().getOrDefault("QUEUE_FOLDER",
            Path.of(System.getProperty("java.io.tmpdir"), "tick-connector-" + MARKET).toString()));

    private static final Names MEMBERS = new Names("type", "id", "instrument", "price", "size", "time", "bid", "ask", "flags");
    private static final Names TYPES = new Names("trade", "quote");

    private final Utf8JsonParser parser = new Utf8JsonParser();
    private final Bytes queued = new Bytes();
    private final MessageChannel<InstrumentMessage> out;

    public TickConnector(final String market, final MessageChannel<InstrumentMessage> out) {
        this.out = out;
        parser.setListener(new Listener(market));
    }

    public void onMarketMessage(final byte[] json) {
        parser.parseAndEoj(json);
    }

    /**
     * A message from the queue, parsed in place: straight from the queue's segment, with no copy.
     */
    @Override
    public boolean onMessage(final long seq, final AtomicBuffer buffer, final int offset, final int length) {
        parser.parseAndEoj(queued.of(buffer, offset, length));
        return true;
    }

    @SuppressWarnings("try") // the live setting is only held open
    public static void main(final String[] args) throws Exception {
        final List<String> instruments = instrumentsOf(METADATA);
        empty(QUEUE_FOLDER); // the queue is a buffer, not a record: it starts empty
        try (DXTickDB db = Streams.connect(TIMEBASE);
             TickLoader<InstrumentMessage> loader = Streams.loader(Streams.getOrCreate(db,
                     Streams.ticks(Streams.today()), Trade.class, Quote.class));
             SegmentManager manager = SegmentManager.builder()
                     .withSegmentSize(1 << 20)
                     .withMaxMemoryBytes(QUEUE_MEMORY) // off-heap; what does not fit goes to disk
                     .withDiskMode(DiskMode.OVERFLOW)
                     .withDeleteConsumed(true)
                     .build();
             LiveSetting live = LiveSetting.watch("rate", "tick-connector-" + MARKET, RATE, messages -> {
                 if (messages > 0 && messages != rate) {
                     rate = (int) messages;
                     System.out.printf("%s: %d messages/s, from discas%n", MARKET, messages);
                 }
             })) {
            final SegmentedQueue queue = manager.open(QUEUE_FOLDER, ReadMode.TAILING);
            final TickConnector connector = new TickConnector(MARKET, loader);
            start("market", () -> feed(new SimulatedMarket(MARKET, instruments), queue.writer()));
            start("timebase", () -> {
                while (true) {
                    if (queue.reader().poll(connector, 256) == 0) {
                        LockSupport.parkNanos(100_000);
                    }
                }
            });
            System.out.printf("%s: %d instruments at %d messages/s into %s%n",
                    MARKET, instruments.size(), RATE, Streams.ticks(Streams.today()));

            long report = System.nanoTime();
            boolean behind = false;
            while (true) { // the queue's manager: prepares segments, moves an overflow to disk and back
                if (manager.doWork() == 0) {
                    LockSupport.parkNanos(100_000);
                }
                if (System.nanoTime() - report > 5_000_000_000L) {
                    report = System.nanoTime();
                    final long waiting = queue.writerSeq() - queue.readerSeq();
                    if (waiting > rate) { // more than a second behind
                        behind = true;
                        System.out.printf("%s: %d messages wait for TimeBase, %d MB of them in memory%n",
                                MARKET, waiting, manager.usedMemoryBytes() >> 20);
                    } else if (behind) {
                        behind = false;
                        System.out.printf("%s: TimeBase has caught up, %d messages wait%n", MARKET, waiting);
                    }
                }
            }
        }
    }

    /**
     * Reads the market at its own speed and puts every message into the queue as it came.
     */
    private static void feed(final SimulatedMarket market, final QueueWriter queue) {
        final UnsafeBuffer message = new UnsafeBuffer(new byte[0]);
        long next = System.nanoTime();
        while (true) {
            final ByteArray json = market.next();
            message.wrap(json.array()); // the same array until it grows
            while (queue.offer(message, json.start(), json.length()) == QueueWriter.REJECTED) {
                LockSupport.parkNanos(10_000); // the manager has not prepared the next segment yet
            }
            next += 1_000_000_000L / rate;
            LockSupport.parkNanos(next - System.nanoTime());
        }
    }

    private static void start(final String name, final Runnable work) {
        final Thread thread = new Thread(work, name);
        thread.setDaemon(true);
        thread.start();
    }

    private static void empty(final Path folder) throws Exception {
        Files.createDirectories(folder);
        try (var files = Files.list(folder)) {
            for (final Path file : (Iterable<Path>) files::iterator) {
                Files.delete(file);
            }
        }
    }

    /**
     * The instruments to simulate, as the metadata service lists them.
     */
    static List<String> instrumentsOf(final String metadata) throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            final String body = client.send(HttpRequest.newBuilder(URI.create(metadata + "/v1/instruments")).build(),
                    HttpResponse.BodyHandlers.ofString()).body();
            final JsonArray array = new JsonValueParser().parseAndEoj(body).asArrayRequired();
            final List<String> result = new ArrayList<>(array.size());
            for (int i = 0; i < array.size(); i++) {
                result.add(array.getStringRequired(i));
            }
            return result;
        }
    }

    private final class Listener extends JsonParserListenerAdapter {
        private final Trade trade = new Trade();
        private final Quote quote = new Quote();
        private final StringBuilder symbol = new StringBuilder(); // COBX:ACME, the instrument on this market
        private final int prefix;
        private final MutableJsonNumber price = new MutableJsonNumber();
        private final MutableJsonNumber bid = new MutableJsonNumber();
        private final MutableJsonNumber ask = new MutableJsonNumber();
        private String member = "";
        private String type = "";
        private long id;
        private long size;
        private long time;
        private int flags;

        Listener(final String market) {
            final long id = ExchangeCodec.codeToLong(market);
            trade.setMarket(id);
            quote.setMarket(id);
            symbol.append(market).append(Instruments.SEPARATOR);
            prefix = symbol.length();
        }

        @Override
        public boolean onObjectStarted() {
            type = "";
            symbol.setLength(prefix);
            price.set(0, 0);
            bid.set(0, 0);
            ask.set(0, 0);
            id = 0;
            size = 0;
            time = 0;
            flags = 0;
            return true;
        }

        @Override
        public boolean onObjectMember(final CharSequence name) {
            member = MEMBERS.of(name);
            return true;
        }

        @Override
        public boolean onStringValue(final CharSequence value) {
            switch (member) {
                case "type" -> type = TYPES.of(value);
                case "instrument" -> symbol.append(value);
                case "price" -> decimal(value, price);
                case "bid" -> decimal(value, bid);
                case "ask" -> decimal(value, ask);
                case "flags" -> flags |= "LATE_ARRIVAL".contentEquals(value) ? Trade.LATE_ARRIVAL : 0;
                default -> { }
            }
            return true;
        }

        @Override
        public boolean onNumberValue(final JsonNumber value) {
            if (value.exp() == 0) {
                switch (member) {
                    case "id" -> id = value.mantissa();
                    case "size" -> size = value.mantissa();
                    case "time" -> time = value.mantissa();
                    default -> { }
                }
            }
            return true;
        }

        @Override
        public boolean onObjectEnded() {
            if (symbol.length() == prefix || time <= 0) {
                return true;
            }
            if (type.equals("trade") && id > 0 && price.mantissa() > 0 && size > 0) {
                trade.setSymbol(symbol);
                trade.setTimeStampMs(InstrumentMessage.TIMESTAMP_UNKNOWN); // TimeBase stamps the receive time
                trade.setId(id);
                trade.setPrice(decimal64(price));
                trade.setSize(size);
                trade.setExchangeTime(time);
                trade.setFlags(flags);
                out.send(trade);
            } else if (type.equals("quote") && bid.mantissa() > 0 && ask.mantissa() > 0) {
                quote.setSymbol(symbol);
                quote.setTimeStampMs(InstrumentMessage.TIMESTAMP_UNKNOWN);
                quote.setBid(decimal64(bid));
                quote.setAsk(decimal64(ask));
                quote.setExchangeTime(time);
                out.send(quote);
            }
            return true;
        }
    }

    /**
     * Parses a price sent as a string, {@code "101.25"}, into mantissa and exponent, {@code 10125} and {@code -2}.
     * Anything that is not a number, or does not fit a long, becomes 0, which no price is.
     */
    private static void decimal(final CharSequence text, final MutableJsonNumber to) {
        try {
            if (JsonParser.parseNumber(text, to)) {
                to.set(0, 0);
            }
        } catch (final IllegalArgumentException notANumber) {
            to.set(0, 0);
        }
    }

    /**
     * The number as a Decimal64, with its scale: {@code "101.20"} stays 10120 at scale 2.
     */
    @Decimal
    private static long decimal64(final JsonNumber number) {
        return Decimal64Utils.fromFixedPoint(number.mantissa(), -number.exp());
    }

    /**
     * A region of a d4m buffer as green-jelly's input: the parser reads the bytes where they are.
     */
    private static final class Bytes implements ByteSequence {
        private AtomicBuffer buffer;
        private int offset;
        private int length;

        Bytes of(final AtomicBuffer buffer, final int offset, final int length) {
            this.buffer = buffer;
            this.offset = offset;
            this.length = length;
            return this;
        }

        @Override
        public int length() {
            return length;
        }

        @Override
        public byte byteAt(final int index) {
            return buffer.getByte(offset + index);
        }
    }
}
