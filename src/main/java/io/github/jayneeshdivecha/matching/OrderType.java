package io.github.jayneeshdivecha.matching;

/**
 * LIMIT: trade at this price or better; any remainder rests in the book.
 * MARKET: trade immediately at the best available prices; any remainder is cancelled.
 */
public enum OrderType {
    LIMIT,
    MARKET
}
