package io.github.jayneeshdivecha.matching;

/**
 * One order. Prices are whole numbers of "ticks" (for example pence), never
 * doubles, because binary floating point cannot represent 0.1 exactly and
 * money must add up exactly.
 *
 * <p>The {@code previous}/{@code next} fields make each order a node in its
 * price level's doubly linked list, so a cancel can unlink it in O(1)
 * without searching the queue.
 */
public final class Order {
    private final long id;
    private final Side side;
    private final OrderType type;
    private final TimeInForce timeInForce;
    private final long price;
    private long quantity;
    private long remaining;

    Order previous;
    Order next;
    PriceLevel level;

    private Order(long id, Side side, OrderType type, TimeInForce timeInForce, long price, long quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("quantity must be positive");
        }
        if (type == OrderType.LIMIT && price <= 0) {
            throw new IllegalArgumentException("limit price must be positive");
        }
        this.id = id;
        this.side = side;
        this.type = type;
        this.timeInForce = timeInForce;
        this.price = price;
        this.quantity = quantity;
        this.remaining = quantity;
    }

    public static Order limit(long id, Side side, long price, long quantity) {
        return new Order(id, side, OrderType.LIMIT, TimeInForce.GTC, price, quantity);
    }

    public static Order limit(long id, Side side, long price, long quantity, TimeInForce timeInForce) {
        return new Order(id, side, OrderType.LIMIT, timeInForce, price, quantity);
    }

    public static Order market(long id, Side side, long quantity) {
        return new Order(id, side, OrderType.MARKET, TimeInForce.IOC, 0, quantity);
    }

    /** Would this order accept a trade at the given resting price? */
    boolean acceptsPrice(long restingPrice) {
        if (type == OrderType.MARKET) {
            return true;
        }
        return side == Side.BUY ? restingPrice <= price : restingPrice >= price;
    }

    void fill(long amount) {
        if (amount <= 0 || amount > remaining) {
            throw new IllegalStateException("invalid fill of " + amount + " with " + remaining + " remaining");
        }
        remaining -= amount;
    }

    /** Shrink the order in place (used by modify), keeping what has already traded. */
    void reduceQuantityTo(long newQuantity) {
        long reduction = quantity - newQuantity;
        if (reduction <= 0 || reduction >= remaining) {
            throw new IllegalArgumentException("can only reduce, and must leave something to trade");
        }
        quantity = newQuantity;
        remaining -= reduction;
    }

    public long id() { return id; }
    public Side side() { return side; }
    public OrderType type() { return type; }
    public TimeInForce timeInForce() { return timeInForce; }
    public long price() { return price; }
    public long quantity() { return quantity; }
    public long remaining() { return remaining; }
    public long filled() { return quantity - remaining; }
    public boolean isFilled() { return remaining == 0; }

    @Override
    public String toString() {
        String at = type == OrderType.MARKET ? "MKT" : Long.toString(price);
        return "Order[" + id + " " + side + " " + remaining + "/" + quantity + " @ " + at + "]";
    }
}
