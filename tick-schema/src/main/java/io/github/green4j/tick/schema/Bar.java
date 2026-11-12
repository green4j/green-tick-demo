package io.github.green4j.tick.schema;

import com.epam.deltix.dfp.Decimal;
import com.epam.deltix.timebase.messages.InstrumentMessage;
import com.epam.deltix.timebase.messages.SchemaDataType;
import com.epam.deltix.timebase.messages.SchemaElement;
import com.epam.deltix.timebase.messages.SchemaType;

/**
 * A one-minute trade bar of an instrument, consolidated across the markets. {@code minute} is the start of the
 * minute by exchange time; open and close are the first and the last trade of the minute by exchange time. Prices
 * are exact, as Decimal64.
 */
public class Bar extends InstrumentMessage {
    private long minute;
    @Decimal
    private long open;
    @Decimal
    private long high;
    @Decimal
    private long low;
    @Decimal
    private long close;
    private long volume;
    private long trades;

    @SchemaElement
    public long getMinute() {
        return minute;
    }

    public void setMinute(final long minute) {
        this.minute = minute;
    }

    @SchemaElement
    @SchemaType(dataType = SchemaDataType.FLOAT, encoding = "DECIMAL64")
    @Decimal
    public long getOpen() {
        return open;
    }

    public void setOpen(@Decimal final long open) {
        this.open = open;
    }

    @SchemaElement
    @SchemaType(dataType = SchemaDataType.FLOAT, encoding = "DECIMAL64")
    @Decimal
    public long getHigh() {
        return high;
    }

    public void setHigh(@Decimal final long high) {
        this.high = high;
    }

    @SchemaElement
    @SchemaType(dataType = SchemaDataType.FLOAT, encoding = "DECIMAL64")
    @Decimal
    public long getLow() {
        return low;
    }

    public void setLow(@Decimal final long low) {
        this.low = low;
    }

    @SchemaElement
    @SchemaType(dataType = SchemaDataType.FLOAT, encoding = "DECIMAL64")
    @Decimal
    public long getClose() {
        return close;
    }

    public void setClose(@Decimal final long close) {
        this.close = close;
    }

    @SchemaElement
    public long getVolume() {
        return volume;
    }

    public void setVolume(final long volume) {
        this.volume = volume;
    }

    @SchemaElement
    public long getTrades() {
        return trades;
    }

    public void setTrades(final long trades) {
        this.trades = trades;
    }
}
