package io.github.green4j.tick.schema;

import com.epam.deltix.dfp.Decimal;
import com.epam.deltix.timebase.messages.InstrumentMessage;
import com.epam.deltix.timebase.messages.SchemaDataType;
import com.epam.deltix.timebase.messages.SchemaElement;
import com.epam.deltix.timebase.messages.SchemaType;
import com.epam.deltix.util.annotations.Alphanumeric;

/**
 * The best bid and ask of an instrument on one market, exact as Decimal64, with the exchange time.
 */
public class Quote extends InstrumentMessage {
    private long market;
    @Decimal
    private long bid;
    @Decimal
    private long ask;
    private long exchangeTime;

    /**
     * The market id, {@code "COBX"}, as a long: {@code ExchangeCodec.codeToLong("COBX")}; no string per message.
     */
    @SchemaElement
    @SchemaType(dataType = SchemaDataType.VARCHAR, encoding = "ALPHANUMERIC(10)")
    @Alphanumeric
    public long getMarket() {
        return market;
    }

    public void setMarket(final long market) {
        this.market = market;
    }

    @SchemaElement
    @SchemaType(dataType = SchemaDataType.FLOAT, encoding = "DECIMAL64")
    @Decimal
    public long getBid() {
        return bid;
    }

    public void setBid(@Decimal final long bid) {
        this.bid = bid;
    }

    @SchemaElement
    @SchemaType(dataType = SchemaDataType.FLOAT, encoding = "DECIMAL64")
    @Decimal
    public long getAsk() {
        return ask;
    }

    public void setAsk(@Decimal final long ask) {
        this.ask = ask;
    }

    @SchemaElement
    public long getExchangeTime() {
        return exchangeTime;
    }

    public void setExchangeTime(final long exchangeTime) {
        this.exchangeTime = exchangeTime;
    }
}
