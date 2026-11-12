package io.github.green4j.tick.schema;

import com.epam.deltix.dfp.Decimal;
import com.epam.deltix.timebase.messages.InstrumentMessage;
import com.epam.deltix.timebase.messages.SchemaDataType;
import com.epam.deltix.timebase.messages.SchemaElement;
import com.epam.deltix.timebase.messages.SchemaType;
import com.epam.deltix.util.annotations.Alphanumeric;

/**
 * The best bid and the best ask of an instrument across the markets, the market of each, and the spread. Prices
 * are exact, as Decimal64. {@code exchangeTime} is the time of the quote that made this one.
 */
public class ConsolidatedQuote extends InstrumentMessage {
    @Decimal
    private long bid;
    private long bidMarket;
    @Decimal
    private long ask;
    private long askMarket;
    @Decimal
    private long spread;
    private long exchangeTime;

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
    @SchemaType(dataType = SchemaDataType.VARCHAR, encoding = "ALPHANUMERIC(10)")
    @Alphanumeric
    public long getBidMarket() {
        return bidMarket;
    }

    public void setBidMarket(final long bidMarket) {
        this.bidMarket = bidMarket;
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
    @SchemaType(dataType = SchemaDataType.VARCHAR, encoding = "ALPHANUMERIC(10)")
    @Alphanumeric
    public long getAskMarket() {
        return askMarket;
    }

    public void setAskMarket(final long askMarket) {
        this.askMarket = askMarket;
    }

    @SchemaElement
    @SchemaType(dataType = SchemaDataType.FLOAT, encoding = "DECIMAL64")
    @Decimal
    public long getSpread() {
        return spread;
    }

    public void setSpread(@Decimal final long spread) {
        this.spread = spread;
    }

    @SchemaElement
    public long getExchangeTime() {
        return exchangeTime;
    }

    public void setExchangeTime(final long exchangeTime) {
        this.exchangeTime = exchangeTime;
    }
}
