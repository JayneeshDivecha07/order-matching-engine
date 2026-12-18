package io.github.jayneeshdivecha.matching;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Throws thousands of random orders and cancels at the book and checks rules
 * that must hold after every single step, whatever the orders were.
 */
class OrderBookRandomisedTest {

    @ParameterizedTest
    @ValueSource(longs = {1, 2, 3, 4, 5})
    void invariantsHoldUnderRandomOrderFlow(long seed) {
        Random random = new Random(seed);
        OrderBook book = new OrderBook();
        Map<Long, Long> submittedQuantity = new HashMap<>();
        Map<Long, Long> tradedQuantity = new HashMap<>();
        long nextId = 1;

        for (int step = 0; step < 20_000; step++) {
            if (random.nextInt(10) < 2 && nextId > 1) {
                book.cancel(1 + random.nextLong(nextId - 1));
            } else {
                long id = nextId++;
                Side side = random.nextBoolean() ? Side.BUY : Side.SELL;
                long quantity = 1 + random.nextInt(100);
                Order order = random.nextInt(10) == 0
                        ? Order.market(id, side, quantity)
                        : Order.limit(id, side, 90 + random.nextInt(21), quantity,
                                TimeInForce.values()[random.nextInt(10) < 8 ? 0 : 1 + random.nextInt(2)]);
                submittedQuantity.put(id, quantity);
                OrderResult result = book.submit(order);

                long filled = 0;
                for (Trade trade : result.trades()) {
                    assertTrue(trade.quantity() > 0, "every trade has a positive quantity");
                    if (order.type() == OrderType.LIMIT) {
                        assertTrue(order.acceptsPrice(trade.price()), "trade within the incoming limit");
                    }
                    tradedQuantity.merge(trade.buyOrderId(), trade.quantity(), Long::sum);
                    tradedQuantity.merge(trade.sellOrderId(), trade.quantity(), Long::sum);
                    filled += trade.quantity();
                }
                assertEquals(order.filled(), filled, "order's filled amount matches its trades");
                if (order.timeInForce() == TimeInForce.FOK) {
                    assertTrue(filled == 0 || filled == quantity, "fill-or-kill is all or nothing");
                }
            }

            // The book is never crossed: the best bid is always below the best ask.
            if (book.bestBid().isPresent() && book.bestAsk().isPresent()) {
                assertTrue(book.bestBid().getAsLong() < book.bestAsk().getAsLong(), "book crossed at step " + step);
            }
        }

        // No order ever traded more than it asked for.
        tradedQuantity.forEach((id, traded) ->
                assertTrue(traded <= submittedQuantity.get(id), "order " + id + " over-filled"));
    }
}
