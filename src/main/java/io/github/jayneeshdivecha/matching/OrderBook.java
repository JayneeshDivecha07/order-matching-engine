package io.github.jayneeshdivecha.matching;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.TreeMap;

/**
 * A limit order book for one instrument, matching with price-time priority:
 * the best price trades first, and at the same price the oldest order trades
 * first.
 *
 * <p>Data structures:
 * <ul>
 *   <li>Bids and asks are each a {@link TreeMap} from price to {@link PriceLevel}.
 *       Bids are sorted highest first and asks lowest first, so the best price
 *       on either side is always {@code firstEntry()}: O(log P) for P price levels.</li>
 *   <li>A {@link HashMap} from order id to order gives O(1) lookup for cancels.
 *       Together with the linked list inside each price level, a cancel is
 *       O(1) plus O(log P) if the level becomes empty and is removed.</li>
 * </ul>
 *
 * <p>Not thread-safe: an exchange typically runs each book on a single thread
 * and feeds it orders through a queue, which keeps matching deterministic.
 */
public final class OrderBook {
    private final NavigableMap<Long, PriceLevel> bids = new TreeMap<>(Collections.reverseOrder());
    private final NavigableMap<Long, PriceLevel> asks = new TreeMap<>();
    private final Map<Long, Order> restingOrders = new HashMap<>();
    private long tradeSequence;

    /** Match an incoming order against the book, then rest or cancel what is left. */
    public OrderResult submit(Order order) {
        if (restingOrders.containsKey(order.id())) {
            return new OrderResult(order, OrderResult.Status.REJECTED, List.of());
        }
        if (order.timeInForce() == TimeInForce.FOK && availableToFill(order) < order.quantity()) {
            return new OrderResult(order, OrderResult.Status.CANCELLED, List.of());
        }

        List<Trade> trades = match(order);

        if (order.isFilled()) {
            return new OrderResult(order, OrderResult.Status.FILLED, trades);
        }
        if (order.type() == OrderType.LIMIT && order.timeInForce() == TimeInForce.GTC) {
            rest(order);
            return new OrderResult(order, OrderResult.Status.RESTING, trades);
        }
        return new OrderResult(order, OrderResult.Status.CANCELLED, trades);
    }

    /** Remove a resting order. Returns false if it is not in the book (unknown, filled or already cancelled). */
    public boolean cancel(long orderId) {
        Order order = restingOrders.remove(orderId);
        if (order == null) {
            return false;
        }
        PriceLevel level = order.level;
        level.remove(order);
        if (level.isEmpty()) {
            sideOf(order.side()).remove(level.price());
        }
        return true;
    }

    /**
     * Change a resting order's price or quantity.
     *
     * <p>Reducing the quantity at the same price keeps the order's place in
     * the queue, because it does not disadvantage anyone behind it. Any other
     * change (new price, or more quantity) is treated as cancel-and-replace
     * and the order goes to the back of the queue, otherwise traders could
     * jump the queue by placing a tiny order early and enlarging it later.
     *
     * <p>Quantities are totals including anything already traded, as on real
     * exchanges. Returns empty if the order is not resting in the book.
     */
    public Optional<OrderResult> modify(long orderId, long newPrice, long newQuantity) {
        Order existing = restingOrders.get(orderId);
        if (existing == null) {
            return Optional.empty();
        }
        long alreadyFilled = existing.filled();
        if (newPrice == existing.price() && newQuantity < existing.quantity() && newQuantity > alreadyFilled) {
            long reduction = existing.quantity() - newQuantity;
            existing.reduceQuantityTo(newQuantity);
            existing.level.reduce(reduction);
            return Optional.of(new OrderResult(existing, OrderResult.Status.RESTING, List.of()));
        }
        cancel(orderId);
        long newRemaining = newQuantity - alreadyFilled;
        if (newRemaining <= 0) {
            return Optional.of(new OrderResult(existing, OrderResult.Status.CANCELLED, List.of()));
        }
        return Optional.of(submit(Order.limit(orderId, existing.side(), newPrice, newRemaining)));
    }

    private List<Trade> match(Order incoming) {
        List<Trade> trades = new ArrayList<>();
        NavigableMap<Long, PriceLevel> opposite = sideOf(incoming.side().opposite());

        while (!incoming.isFilled() && !opposite.isEmpty()) {
            PriceLevel best = opposite.firstEntry().getValue();
            if (!incoming.acceptsPrice(best.price())) {
                break; // the book no longer crosses
            }
            while (!incoming.isFilled() && !best.isEmpty()) {
                Order resting = best.first();
                long quantity = Math.min(incoming.remaining(), resting.remaining());
                incoming.fill(quantity);
                resting.fill(quantity);
                best.reduce(quantity);
                trades.add(trade(incoming, resting, best.price(), quantity));
                if (resting.isFilled()) {
                    best.remove(resting);
                    restingOrders.remove(resting.id());
                }
            }
            if (best.isEmpty()) {
                opposite.pollFirstEntry();
            }
        }
        return trades;
    }

    /** How much of this order could trade right now, stopping once we know it is enough. */
    private long availableToFill(Order order) {
        long available = 0;
        for (PriceLevel level : sideOf(order.side().opposite()).values()) {
            if (!order.acceptsPrice(level.price()) || available >= order.quantity()) {
                break;
            }
            available += level.totalQuantity();
        }
        return available;
    }

    private void rest(Order order) {
        sideOf(order.side()).computeIfAbsent(order.price(), PriceLevel::new).add(order);
        restingOrders.put(order.id(), order);
    }

    private Trade trade(Order incoming, Order resting, long price, long quantity) {
        boolean incomingBuys = incoming.side() == Side.BUY;
        return new Trade(
                incomingBuys ? incoming.id() : resting.id(),
                incomingBuys ? resting.id() : incoming.id(),
                price, quantity, incoming.side(), ++tradeSequence);
    }

    private NavigableMap<Long, PriceLevel> sideOf(Side side) {
        return side == Side.BUY ? bids : asks;
    }

    public OptionalLong bestBid() {
        return bids.isEmpty() ? OptionalLong.empty() : OptionalLong.of(bids.firstKey());
    }

    public OptionalLong bestAsk() {
        return asks.isEmpty() ? OptionalLong.empty() : OptionalLong.of(asks.firstKey());
    }

    /** The top {@code levels} price levels on one side, best first. */
    public List<LevelView> depth(Side side, int levels) {
        List<LevelView> view = new ArrayList<>();
        Iterator<PriceLevel> it = sideOf(side).values().iterator();
        while (it.hasNext() && view.size() < levels) {
            PriceLevel level = it.next();
            view.add(new LevelView(level.price(), level.totalQuantity(), level.orderCount()));
        }
        return view;
    }

    public boolean contains(long orderId) {
        return restingOrders.containsKey(orderId);
    }

    public int restingOrderCount() {
        return restingOrders.size();
    }
}
