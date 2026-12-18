package io.github.jayneeshdivecha.matching;

import static io.github.jayneeshdivecha.matching.OrderResult.Status.CANCELLED;
import static io.github.jayneeshdivecha.matching.OrderResult.Status.FILLED;
import static io.github.jayneeshdivecha.matching.OrderResult.Status.REJECTED;
import static io.github.jayneeshdivecha.matching.OrderResult.Status.RESTING;
import static io.github.jayneeshdivecha.matching.Side.BUY;
import static io.github.jayneeshdivecha.matching.Side.SELL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.OptionalLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class OrderBookTest {
    private OrderBook book;

    @BeforeEach
    void setUp() {
        book = new OrderBook();
    }

    @Nested
    class Resting {
        @Test
        void nonCrossingOrdersRestOnTheirOwnSide() {
            assertEquals(RESTING, book.submit(Order.limit(1, BUY, 99, 10)).status());
            assertEquals(RESTING, book.submit(Order.limit(2, SELL, 101, 10)).status());
            assertEquals(OptionalLong.of(99), book.bestBid());
            assertEquals(OptionalLong.of(101), book.bestAsk());
        }

        @Test
        void bestBidIsHighestAndBestAskIsLowest() {
            book.submit(Order.limit(1, BUY, 98, 10));
            book.submit(Order.limit(2, BUY, 99, 10));
            book.submit(Order.limit(3, SELL, 103, 10));
            book.submit(Order.limit(4, SELL, 102, 10));
            assertEquals(OptionalLong.of(99), book.bestBid());
            assertEquals(OptionalLong.of(102), book.bestAsk());
        }

        @Test
        void depthAggregatesOrdersAtTheSamePrice() {
            book.submit(Order.limit(1, BUY, 99, 10));
            book.submit(Order.limit(2, BUY, 99, 5));
            book.submit(Order.limit(3, BUY, 98, 7));
            assertEquals(List.of(new LevelView(99, 15, 2), new LevelView(98, 7, 1)), book.depth(BUY, 5));
        }

        @Test
        void duplicateIdOfARestingOrderIsRejected() {
            book.submit(Order.limit(1, BUY, 99, 10));
            assertEquals(REJECTED, book.submit(Order.limit(1, BUY, 98, 10)).status());
        }
    }

    @Nested
    class Matching {
        @Test
        void crossingOrderTradesAtTheRestingPrice() {
            book.submit(Order.limit(1, SELL, 100, 10));
            OrderResult result = book.submit(Order.limit(2, BUY, 105, 10));
            assertEquals(FILLED, result.status());
            assertEquals(List.of(new Trade(2, 1, 100, 10, BUY, 1)), result.trades());
            assertTrue(book.bestAsk().isEmpty());
        }

        @Test
        void betterPricesTradeFirst() {
            book.submit(Order.limit(1, SELL, 102, 10));
            book.submit(Order.limit(2, SELL, 100, 10));
            book.submit(Order.limit(3, SELL, 101, 10));
            List<Trade> trades = book.submit(Order.limit(4, BUY, 102, 25)).trades();
            assertEquals(List.of(100L, 101L, 102L), trades.stream().map(Trade::price).toList());
            assertEquals(List.of(10L, 10L, 5L), trades.stream().map(Trade::quantity).toList());
        }

        @Test
        void atTheSamePriceTheOldestOrderTradesFirst() {
            book.submit(Order.limit(1, SELL, 100, 10));
            book.submit(Order.limit(2, SELL, 100, 10));
            List<Trade> trades = book.submit(Order.limit(3, BUY, 100, 15)).trades();
            assertEquals(List.of(1L, 2L), trades.stream().map(Trade::sellOrderId).toList());
            assertEquals(List.of(10L, 5L), trades.stream().map(Trade::quantity).toList());
            assertEquals(List.of(new LevelView(100, 5, 1)), book.depth(SELL, 5));
        }

        @Test
        void partiallyFilledLimitOrderRestsTheRemainder() {
            book.submit(Order.limit(1, SELL, 100, 4));
            OrderResult result = book.submit(Order.limit(2, BUY, 100, 10));
            assertEquals(RESTING, result.status());
            assertEquals(4, result.filledQuantity());
            assertEquals(List.of(new LevelView(100, 6, 1)), book.depth(BUY, 5));
        }

        @Test
        void limitOrderDoesNotTradeBeyondItsPrice() {
            book.submit(Order.limit(1, SELL, 100, 5));
            book.submit(Order.limit(2, SELL, 101, 5));
            OrderResult result = book.submit(Order.limit(3, BUY, 100, 10));
            assertEquals(5, result.filledQuantity());
            assertEquals(OptionalLong.of(100), book.bestBid());
            assertEquals(OptionalLong.of(101), book.bestAsk());
        }

        @Test
        void sellAggressorTradesAgainstHighestBid() {
            book.submit(Order.limit(1, BUY, 99, 10));
            book.submit(Order.limit(2, BUY, 100, 10));
            Trade trade = book.submit(Order.limit(3, SELL, 95, 10)).trades().get(0);
            assertEquals(new Trade(2, 3, 100, 10, SELL, 1), trade);
        }

        @Test
        void tradeSequenceNumbersIncrease() {
            book.submit(Order.limit(1, SELL, 100, 1));
            book.submit(Order.limit(2, SELL, 100, 1));
            List<Trade> trades = book.submit(Order.limit(3, BUY, 100, 2)).trades();
            assertEquals(List.of(1L, 2L), trades.stream().map(Trade::sequence).toList());
        }
    }

    @Nested
    class MarketOrders {
        @Test
        void marketOrderSweepsTheBookAtAnyPrice() {
            book.submit(Order.limit(1, SELL, 100, 5));
            book.submit(Order.limit(2, SELL, 150, 5));
            OrderResult result = book.submit(Order.market(3, BUY, 10));
            assertEquals(FILLED, result.status());
            assertEquals(List.of(100L, 150L), result.trades().stream().map(Trade::price).toList());
        }

        @Test
        void unfilledMarketRemainderIsCancelledNotRested() {
            book.submit(Order.limit(1, SELL, 100, 3));
            OrderResult result = book.submit(Order.market(2, BUY, 10));
            assertEquals(CANCELLED, result.status());
            assertEquals(3, result.filledQuantity());
            assertTrue(book.bestBid().isEmpty());
        }

        @Test
        void marketOrderIntoEmptyBookIsCancelled() {
            assertEquals(CANCELLED, book.submit(Order.market(1, SELL, 10)).status());
        }
    }

    @Nested
    class TimeInForceRules {
        @Test
        void immediateOrCancelTradesWhatItCanAndCancelsTheRest() {
            book.submit(Order.limit(1, SELL, 100, 4));
            OrderResult result = book.submit(Order.limit(2, BUY, 100, 10, TimeInForce.IOC));
            assertEquals(CANCELLED, result.status());
            assertEquals(4, result.filledQuantity());
            assertTrue(book.bestBid().isEmpty());
        }

        @Test
        void fillOrKillDoesNothingIfItCannotFillCompletely() {
            book.submit(Order.limit(1, SELL, 100, 4));
            book.submit(Order.limit(2, SELL, 101, 4));
            OrderResult result = book.submit(Order.limit(3, BUY, 100, 5, TimeInForce.FOK));
            assertEquals(CANCELLED, result.status());
            assertTrue(result.trades().isEmpty());
            assertEquals(List.of(new LevelView(100, 4, 1), new LevelView(101, 4, 1)), book.depth(SELL, 5));
        }

        @Test
        void fillOrKillFillsAcrossLevelsWhenEnoughIsAvailable() {
            book.submit(Order.limit(1, SELL, 100, 4));
            book.submit(Order.limit(2, SELL, 101, 4));
            OrderResult result = book.submit(Order.limit(3, BUY, 101, 8, TimeInForce.FOK));
            assertEquals(FILLED, result.status());
            assertTrue(book.bestAsk().isEmpty());
        }
    }

    @Nested
    class CancelAndModify {
        @Test
        void cancelRemovesOrderAndEmptyLevel() {
            book.submit(Order.limit(1, BUY, 99, 10));
            assertTrue(book.cancel(1));
            assertTrue(book.bestBid().isEmpty());
            assertFalse(book.contains(1));
        }

        @Test
        void cancelUnknownOrFilledOrderReturnsFalse() {
            assertFalse(book.cancel(42));
            book.submit(Order.limit(1, SELL, 100, 5));
            book.submit(Order.limit(2, BUY, 100, 5));
            assertFalse(book.cancel(1));
        }

        @Test
        void cancellingFromTheMiddleOfAQueueKeepsTheOthersInOrder() {
            book.submit(Order.limit(1, SELL, 100, 1));
            book.submit(Order.limit(2, SELL, 100, 1));
            book.submit(Order.limit(3, SELL, 100, 1));
            book.cancel(2);
            List<Trade> trades = book.submit(Order.limit(4, BUY, 100, 2)).trades();
            assertEquals(List.of(1L, 3L), trades.stream().map(Trade::sellOrderId).toList());
        }

        @Test
        void reducingQuantityKeepsQueuePosition() {
            book.submit(Order.limit(1, SELL, 100, 10));
            book.submit(Order.limit(2, SELL, 100, 10));
            book.modify(1, 100, 4);
            List<Trade> trades = book.submit(Order.limit(3, BUY, 100, 5)).trades();
            assertEquals(new Trade(3, 1, 100, 4, BUY, 1), trades.get(0));
            assertEquals(2, trades.get(1).sellOrderId());
        }

        @Test
        void increasingQuantityLosesQueuePosition() {
            book.submit(Order.limit(1, SELL, 100, 5));
            book.submit(Order.limit(2, SELL, 100, 5));
            book.modify(1, 100, 8);
            Trade first = book.submit(Order.limit(3, BUY, 100, 1)).trades().get(0);
            assertEquals(2, first.sellOrderId());
            assertEquals(List.of(new LevelView(100, 12, 2)), book.depth(SELL, 5));
        }

        @Test
        void repricingCanCauseATrade() {
            book.submit(Order.limit(1, SELL, 100, 5));
            book.submit(Order.limit(2, BUY, 98, 5));
            OrderResult result = book.modify(2, 100, 5).orElseThrow();
            assertEquals(FILLED, result.status());
        }

        @Test
        void modifyCountsQuantityAlreadyTraded() {
            book.submit(Order.limit(1, SELL, 100, 10));
            book.submit(Order.limit(2, BUY, 100, 6)); // order 1 now has 4 left
            book.modify(1, 101, 8);                    // total 8, of which 6 traded: 2 left
            assertEquals(List.of(new LevelView(101, 2, 1)), book.depth(SELL, 5));
        }

        @Test
        void modifyUnknownOrderReturnsEmpty() {
            assertTrue(book.modify(99, 100, 5).isEmpty());
        }
    }

    @Nested
    class Validation {
        @Test
        void rejectsNonPositiveQuantity() {
            assertThrows(IllegalArgumentException.class, () -> Order.limit(1, BUY, 100, 0));
        }

        @Test
        void rejectsNonPositiveLimitPrice() {
            assertThrows(IllegalArgumentException.class, () -> Order.limit(1, BUY, 0, 10));
        }
    }
}
