package io.github.jayneeshdivecha.matching;

import java.util.List;

/** What happened to an order when it was submitted. */
public record OrderResult(Order order, Status status, List<Trade> trades) {

    public enum Status {
        /** Fully traded. */
        FILLED,
        /** Some or none traded; the remainder is now resting in the book. */
        RESTING,
        /** Some or none traded; the remainder was cancelled (market, IOC or FOK). */
        CANCELLED,
        /** Refused before matching, e.g. a duplicate id. */
        REJECTED
    }

    public long filledQuantity() {
        return trades.stream().mapToLong(Trade::quantity).sum();
    }
}
