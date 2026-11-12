package io.github.green4j.tick.connector;

import io.github.green4j.jelly.ByteArray;
import io.github.green4j.jelly.JsonGenerator;
import io.github.green4j.jelly.Utf8ByteArrayWriter;

import java.util.List;
import java.util.Random;

/**
 * Stands in for a real market behind its data connector, and sends JSON as many real ones do. Both markets quote
 * around the same fair price, a function of the instrument and the time, so their quotes stay close. The JSON is
 * written by green-jelly into one reused buffer, so the market allocates nothing per message either.
 */
public final class SimulatedMarket {
    private final List<String> instruments;
    private final Random random;
    private final Utf8ByteArrayWriter bytes = new Utf8ByteArrayWriter(256);
    private final JsonGenerator json = new JsonGenerator(bytes, false);
    // from the second of the day: a restarted market goes on instead of repeating its ids, so an id stays
    // unique within the market and the day
    private long nextTradeId = 1 + 1_000 * (System.currentTimeMillis() % 86_400_000 / 1_000);

    public SimulatedMarket(final String market, final List<String> instruments) {
        this.instruments = instruments;
        this.random = new Random(market.hashCode());
    }

    /**
     * @return the next message: mostly quotes, every fifth a trade; valid until the next call
     */
    public ByteArray next() {
        final String instrument = instruments.get(random.nextInt(instruments.size()));
        final long now = System.currentTimeMillis();
        final long fair = fairCents(instrument, now);

        bytes.clear();
        json.startObject();
        if (random.nextInt(5) == 0) {
            final boolean late = random.nextInt(100) == 0; // a rare drift of the exchange time
            final long time = late ? now - random.nextInt(1_000) : now;
            json.objectMember("type");
            json.stringValue("trade");
            json.objectMember("id");
            json.numberValue(nextTradeId++);
            json.objectMember("instrument");
            json.stringValue(instrument);
            json.objectMember("price");
            json.numberValueAsString(fair + random.nextInt(3) - 1, -2);
            json.objectMember("size");
            json.numberValue(100 * (1 + random.nextInt(10)));
            json.objectMember("time");
            json.numberValue(time);
            if (late) {
                json.objectMember("flags");
                json.startArray();
                json.stringValue("LATE_ARRIVAL");
                json.endArray();
            }
        } else {
            json.objectMember("type");
            json.stringValue("quote");
            json.objectMember("instrument");
            json.stringValue(instrument);
            json.objectMember("bid");
            json.numberValueAsString(fair - 1 - random.nextInt(3), -2);
            json.objectMember("ask");
            json.numberValueAsString(fair + 1 + random.nextInt(3), -2);
            json.objectMember("time");
            json.numberValue(now);
        }
        json.endObject();
        json.eoj();
        return bytes;
    }

    /**
     * Between 50 and 250, swinging by half a percent with a period of a few minutes.
     */
    static long fairCents(final String instrument, final long now) {
        final long base = 5_000 + Math.floorMod(instrument.hashCode(), 20_000);
        final double minutes = now / 60_000.0;
        return base + Math.round(base * 0.005 * Math.sin(2 * Math.PI * minutes / (2 + base % 5)));
    }
}
