package io.github.green4j.tick.stream;

import com.epam.deltix.dfp.Decimal;
import com.epam.deltix.dfp.Decimal64Utils;
import io.github.green4j.jelly.JsonGenerator;
import io.github.green4j.newa.json.Utf8JsonWriter;
import io.github.green4j.tick.schema.Bar;
import io.github.green4j.tick.schema.ConsolidatedQuote;
import io.github.green4j.tick.schema.Markets;
import io.github.green4j.tick.schema.Trade;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufAllocator;

/**
 * Renders a message as a JSON text frame, straight into a pooled buffer: no String of the frame and no object
 * per message. Prices are written exactly, as strings.
 */
final class Frames {
    private Frames() {
    }

    static ByteBuf quote(final ConsolidatedQuote quote) {
        return Utf8JsonWriter.write(ByteBufAllocator.DEFAULT, quote, Frames::quote);
    }

    static ByteBuf trade(final Trade trade) {
        return Utf8JsonWriter.write(ByteBufAllocator.DEFAULT, trade, Frames::trade);
    }

    static ByteBuf bar(final Bar bar) {
        return Utf8JsonWriter.write(ByteBufAllocator.DEFAULT, bar, Frames::bar);
    }

    private static void quote(final ConsolidatedQuote q, final JsonGenerator out) {
        start(out, "quote", q.getSymbol());
        out.objectMember("bid");
        decimal(out, q.getBid());
        out.objectMember("bidMarket");
        out.stringValue(Markets.name(q.getBidMarket()));
        out.objectMember("ask");
        decimal(out, q.getAsk());
        out.objectMember("askMarket");
        out.stringValue(Markets.name(q.getAskMarket()));
        out.objectMember("spread");
        decimal(out, q.getSpread());
        out.objectMember("time");
        out.numberValue(q.getExchangeTime());
        out.endObject();
    }

    private static void trade(final Trade t, final JsonGenerator out) {
        start(out, "trade", t.getSymbol());
        out.objectMember("market");
        out.stringValue(Markets.name(t.getMarket()));
        out.objectMember("id");
        out.numberValue(t.getId());
        out.objectMember("price");
        decimal(out, t.getPrice());
        out.objectMember("size");
        out.numberValue(t.getSize());
        out.objectMember("time");
        out.numberValue(t.getExchangeTime());
        if ((t.getFlags() & Trade.LATE_ARRIVAL) != 0) {
            out.objectMember("flags");
            out.startArray();
            out.stringValue("LATE_ARRIVAL");
            out.endArray();
        }
        out.endObject();
    }

    private static void bar(final Bar b, final JsonGenerator out) {
        start(out, "bar", b.getSymbol());
        out.objectMember("minute");
        out.numberValue(b.getMinute());
        out.objectMember("open");
        decimal(out, b.getOpen());
        out.objectMember("high");
        decimal(out, b.getHigh());
        out.objectMember("low");
        decimal(out, b.getLow());
        out.objectMember("close");
        decimal(out, b.getClose());
        out.objectMember("volume");
        out.numberValue(b.getVolume());
        out.objectMember("trades");
        out.numberValue(b.getTrades());
        out.endObject();
    }

    private static void start(final JsonGenerator out, final String type, final CharSequence instrument) {
        out.startObject();
        out.objectMember("type");
        out.stringValue(type);
        out.objectMember("instrument");
        out.stringValue(instrument);
    }

    /**
     * A Decimal64 as an exact string, at its own scale: 101.20 is written {@code "101.20"}.
     */
    private static void decimal(final JsonGenerator out, @Decimal final long value) {
        out.numberValueAsString(Decimal64Utils.getUnscaledValue(value), -Decimal64Utils.getScale(value));
    }
}
