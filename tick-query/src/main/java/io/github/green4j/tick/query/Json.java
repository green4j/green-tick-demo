package io.github.green4j.tick.query;

import com.epam.deltix.dfp.Decimal;
import com.epam.deltix.dfp.Decimal64Utils;
import io.github.green4j.jelly.JsonGenerator;
import io.github.green4j.tick.schema.Bar;
import io.github.green4j.tick.schema.Markets;
import io.github.green4j.tick.schema.Trade;

/**
 * The JSON of the answers, written straight to the response with green-jelly; prices exact, as strings.
 */
final class Json {
    private Json() {
    }

    /**
     * @param instrument {@code null} where it is known from the request
     */
    static void trade(final JsonGenerator out, final Trade trade, final CharSequence instrument,
                      final long received) {
        out.startObject();
        out.objectMember("market");
        out.stringValue(Markets.name(trade.getMarket()));
        out.objectMember("id");
        out.numberValue(trade.getId());
        if (instrument != null) {
            out.objectMember("instrument");
            out.stringValue(instrument);
        }
        out.objectMember("price");
        decimal(out, trade.getPrice());
        out.objectMember("size");
        out.numberValue(trade.getSize());
        out.objectMember("time");
        out.numberValue(trade.getExchangeTime());
        out.objectMember("received");
        out.numberValue(received);
        if ((trade.getFlags() & Trade.LATE_ARRIVAL) != 0) {
            out.objectMember("flags");
            out.startArray();
            out.stringValue("LATE_ARRIVAL");
            out.endArray();
        }
        out.endObject();
    }

    static void bar(final JsonGenerator out, final Bar bar) {
        out.startObject();
        out.objectMember("minute");
        out.numberValue(bar.getMinute());
        out.objectMember("open");
        decimal(out, bar.getOpen());
        out.objectMember("high");
        decimal(out, bar.getHigh());
        out.objectMember("low");
        decimal(out, bar.getLow());
        out.objectMember("close");
        decimal(out, bar.getClose());
        out.objectMember("volume");
        out.numberValue(bar.getVolume());
        out.objectMember("trades");
        out.numberValue(bar.getTrades());
        out.endObject();
    }

    /**
     * A Decimal64 as an exact string, at its own scale: 101.20 is written {@code "101.20"}.
     */
    private static void decimal(final JsonGenerator out, @Decimal final long value) {
        out.numberValueAsString(Decimal64Utils.getUnscaledValue(value), -Decimal64Utils.getScale(value));
    }
}
