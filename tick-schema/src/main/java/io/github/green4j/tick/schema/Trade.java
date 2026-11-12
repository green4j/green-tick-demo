package io.github.green4j.tick.schema;

import com.epam.deltix.dfp.Decimal;
import com.epam.deltix.timebase.messages.InstrumentMessage;
import com.epam.deltix.timebase.messages.SchemaDataType;
import com.epam.deltix.timebase.messages.SchemaElement;
import com.epam.deltix.timebase.messages.SchemaType;
import com.epam.deltix.util.annotations.Alphanumeric;

/**
 * A trade on one market; the symbol is the instrument. The price is an exact Decimal64, 101.25 as the market sent
 * it. {@code id} is unique within the market and the day. The timestamp TimeBase gives the message is
 * the receive time; {@code exchangeTime} is when the trade happened, in epoch milliseconds.
 */
public class Trade extends InstrumentMessage {
    /**
     * The market reported the trade late: its exchange time is behind the time it arrived.
     */
    public static final int LATE_ARRIVAL = 1;

    private long market;
    private long id;
    @Decimal
    private long price;
    private long size;
    private long exchangeTime;
    private int flags;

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
    public long getId() {
        return id;
    }

    public void setId(final long id) {
        this.id = id;
    }

    @SchemaElement
    @SchemaType(dataType = SchemaDataType.FLOAT, encoding = "DECIMAL64")
    @Decimal
    public long getPrice() {
        return price;
    }

    public void setPrice(@Decimal final long price) {
        this.price = price;
    }

    @SchemaElement
    public long getSize() {
        return size;
    }

    public void setSize(final long size) {
        this.size = size;
    }

    @SchemaElement
    public long getExchangeTime() {
        return exchangeTime;
    }

    public void setExchangeTime(final long exchangeTime) {
        this.exchangeTime = exchangeTime;
    }

    /**
     * The flags of the trade, a bit set: {@link #LATE_ARRIVAL}.
     */
    @SchemaElement
    public int getFlags() {
        return flags;
    }

    public void setFlags(final int flags) {
        this.flags = flags;
    }
}
