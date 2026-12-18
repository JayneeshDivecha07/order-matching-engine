# Walkthrough: how the matching engine works

## 1. The problem

An exchange receives a stream of orders like "buy 100 Vodafone shares at up
to 72.50" and "sell 50 at no less than 72.40". It must decide instantly
whether each new order trades with one already waiting, and if not, store it
fairly so that it can trade later. The waiting orders form the **order
book**: bids (buyers) on one side and asks (sellers) on the other.

The fairness rule is **price-time priority**:
1. A better price always goes first (a higher bid, a lower ask).
2. At the same price, whoever arrived first goes first.

## 2. Representing money (`Order`)

Prices are `long` numbers of pence, not `double` pounds. In binary floating
point `0.1 + 0.2 != 0.3`, and an exchange cannot have prices that are almost
equal. The CLI converts typed pounds with `BigDecimal` and refuses anything
that isn't a whole number of pence (`1.005` raises an error rather than
being rounded silently).

## 3. The data structures (`OrderBook`, `PriceLevel`)

```
asks: TreeMap (low → high)          bids: TreeMap (high → low)
  72.40 → [#2 50]                     72.00 → [#3 30] ⇄ [#7 10]
  72.50 → [#1 100]                    71.90 → [#5 20]
```

- Each side is a `TreeMap` (a red-black tree) from price to a `PriceLevel`.
  The bid map uses `Collections.reverseOrder()`, so on *both* sides
  `firstEntry()` is the best price. That means the matching loop is the same
  code for buys and sells.
- A `PriceLevel` is a queue of orders in arrival order. It is a doubly linked
  list where the `previous`/`next` pointers live inside `Order` (an
  "intrusive" list). Why not `ArrayDeque`? Removing an order from the middle
  of a deque (a cancel) means searching it: O(n). With the links in the order
  itself, removal is O(1) once you have the order.
- A `HashMap<Long, Order>` finds any resting order by id in O(1).

So a cancel is: hash lookup → unlink from the list → if the level is now
empty, remove it from the tree.

## 4. Matching (`OrderBook.match`)

```
while the incoming order still has quantity and the other side isn't empty:
    best = best price level on the other side
    if the incoming order won't accept best.price: stop (the book doesn't cross)
    while incoming has quantity and best has orders:
        resting = oldest order at this level
        qty = min(incoming.remaining, resting.remaining)
        trade qty at best.price
        if resting is fully filled: remove it
    if best is empty: remove the level
```

The trade price is always the **resting** order's price: the order that was
in the book first set the price, and the newcomer accepted it. A buyer
willing to pay 73.00 who meets a seller asking 72.50 pays 72.50.

After matching, what's left depends on the order type:

| Order | Remainder |
|:--|:--|
| Limit, GTC | Rests in the book at its price |
| Limit, IOC | Cancelled |
| Market | Cancelled (a market order has no price to rest at) |
| Limit, FOK | Never partial: checked *before* matching |

**Fill-or-kill** must trade its whole quantity or nothing. Rather than
match and then undo, `availableToFill` first walks the opposite side,
adding up the quantity at acceptable prices. It stops as soon as it has
enough, so it is cheap. Only then does it match.

## 5. Modify (`OrderBook.modify`)

Real exchanges let you change an order, but you lose your place in the
queue unless you are only *reducing* the quantity at the same price.
Otherwise someone could post 1 share early to hold a place, then raise it to
10,000 when they want to trade. A reduction is applied in place
(`Order.reduceQuantityTo`). Anything else is cancel-and-resubmit, which may
even trade immediately if the new price crosses the book. Quantities in
`modify` are totals including anything already traded, as on real venues.

## 6. Testing

- **Scenario tests** check each rule with a small, hand-built book where the
  right answer is obvious.
- **The randomised test** is the most valuable. It fires 20,000 random
  orders and cancels (five different random seeds) and after every step
  checks *invariants*, facts that must always be true:
  - the book is never crossed (best bid < best ask), otherwise two orders
    that should have traded are sitting there;
  - every trade respects the incoming order's limit price;
  - FOK orders are all-or-nothing;
  - no order ever trades more than its quantity.
  This finds edge cases that nobody thought to write a test for.

## 7. The benchmark

`Benchmark` generates 2 million operations up front (so random number
generation isn't timed), runs a warm-up pass so the JIT compiles the hot
path, then times each operation with `System.nanoTime()` and reports
throughput and latency percentiles. Percentiles matter more than the average
in trading: a p99.9 of 5.6 µs means 1 operation in 1,000 is slower than that,
usually because of garbage collection or a cache miss.

## Likely interview questions

- *Why a TreeMap rather than a heap (PriorityQueue)?* A heap gives the best
  price fast, but removing an arbitrary price level (when it empties because
  of a cancel) is O(n). A TreeMap does both in O(log P) and lets you walk
  levels in order for market depth.
- *Could you make it faster?* Prices fall in a narrow band, so an array
  indexed by price (ticks from a base) gives O(1) level access. Pooling
  `Order` objects would avoid garbage collection pauses. Real engines also
  avoid boxing (`Long` keys in `TreeMap` allocate).
- *How would you make it handle many symbols at once?* Shard by symbol: one
  thread per book (or group of books), each fed by its own lock-free queue
  (e.g. the LMAX Disruptor pattern). Within a book, single-threaded keeps
  matching deterministic and avoids locks.
- *What happens if the engine crashes?* Nothing here survives. A real
  engine writes every incoming order to a journal before processing it, and
  rebuilds the book by replaying the journal: matching is deterministic, so the
  replay gives the same result.
- *Why is the trade at the resting price?* The resting order was there
  first and set the price. The aggressor showed they'd accept that price or
  better, so they get the better price.
