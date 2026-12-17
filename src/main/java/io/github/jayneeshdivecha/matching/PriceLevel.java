package io.github.jayneeshdivecha.matching;

/**
 * All resting orders at one price, oldest first (time priority).
 *
 * <p>Implemented as an intrusive doubly linked list: the links live in the
 * orders themselves. Adding to the back, removing from the front and
 * removing any order by reference are all O(1).
 */
final class PriceLevel {
    private final long price;
    private Order head;
    private Order tail;
    private long totalQuantity;
    private int orderCount;

    PriceLevel(long price) {
        this.price = price;
    }

    void add(Order order) {
        order.level = this;
        order.previous = tail;
        order.next = null;
        if (tail == null) {
            head = order;
        } else {
            tail.next = order;
        }
        tail = order;
        totalQuantity += order.remaining();
        orderCount++;
    }

    void remove(Order order) {
        if (order.previous == null) {
            head = order.next;
        } else {
            order.previous.next = order.next;
        }
        if (order.next == null) {
            tail = order.previous;
        } else {
            order.next.previous = order.previous;
        }
        totalQuantity -= order.remaining();
        orderCount--;
        order.previous = null;
        order.next = null;
        order.level = null;
    }

    /** Record that a resting order in this level traded some quantity. */
    void reduce(long amount) {
        totalQuantity -= amount;
    }

    Order first() { return head; }
    long price() { return price; }
    long totalQuantity() { return totalQuantity; }
    int orderCount() { return orderCount; }
    boolean isEmpty() { return head == null; }
}
