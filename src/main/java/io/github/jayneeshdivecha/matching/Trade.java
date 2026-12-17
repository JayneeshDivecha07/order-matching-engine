package io.github.jayneeshdivecha.matching;

/**
 * A completed trade between an incoming (aggressor) order and a resting order.
 * The price is always the resting order's price: the order that was in the
 * book first set the price, and the newcomer accepted it.
 */
public record Trade(
        long buyOrderId,
        long sellOrderId,
        long price,
        long quantity,
        Side aggressorSide,
        long sequence) {
}
