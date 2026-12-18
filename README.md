# Order matching engine

A limit order book and matching engine in Java 21: the component at the heart
of a stock exchange that takes buy and sell orders and decides who trades with
whom, at what price. No external libraries apart from JUnit.

- **Price-time priority**: the best price trades first; at the same price, the earliest order trades first.
- **Order types**: limit and market orders, with good-'til-cancelled, immediate-or-cancel and fill-or-kill.
- **Cancel and modify**, with the real-exchange rule that only a quantity *reduction* keeps an order's place in the queue.
- **Exact prices**: whole pence (`long`), never `double`.
- **36 unit tests**, including a randomised test that fires 100,000 random orders and cancels and checks the book's invariants after every one.
- **About 2.6 million operations a second** in a single-threaded benchmark (details below).

## Try it

```bash
mvn package
java -jar target/order-matching-engine-1.0.0.jar
```

```
> SELL VOD 100 72.50
Order #1 RESTING: 0 of 100 filled
> SELL VOD 50 72.40
Order #2 RESTING: 0 of 50 filled
> BUY VOD 120 72.50
  TRADE 50 @ 72.40 (buy #3, sell #2)
  TRADE 70 @ 72.50 (buy #3, sell #1)
Order #3 FILLED: 120 of 120 filled
> BOOK VOD
      ASKS
           72.50        30  (1)
      ----------------------
      BIDS
```

The buy order at 72.50 first takes the cheaper 72.40 offer, then the rest at
72.50, and each trade happens at the *resting* order's price. Type `HELP` for
all commands (market orders, IOC/FOK, cancel, modify, multiple symbols).

## Design

| Need | Data structure | Cost |
|:--|:--|:--|
| Find the best bid / ask | `TreeMap<price, PriceLevel>` per side (bids sorted high to low) | O(log P) |
| Keep orders at one price in arrival order | Doubly linked list inside each `PriceLevel` | O(1) add / remove front |
| Cancel any order by id | `HashMap<id, Order>`, then unlink from its level's list | O(1), plus O(log P) if the level empties |

P is the number of distinct price levels, which is small in practice.

The main classes are in `src/main/java/io/github/jayneeshdivecha/matching/`:

| Class | Role |
|:--|:--|
| `OrderBook` | Matching, resting, cancel, modify, market depth |
| `PriceLevel` | FIFO queue of orders at one price (intrusive linked list) |
| `Order` | An order and its remaining quantity |
| `Trade`, `OrderResult`, `LevelView` | Immutable records describing what happened |
| `cli/ExchangeCli` | Interactive command line, one book per symbol |
| `bench/Benchmark` | Throughput and latency measurement |

[WALKTHROUGH.md](WALKTHROUGH.md) explains the matching algorithm step by step,
with the reasoning behind each decision.

## Benchmark

```bash
mvn package
java -cp target/classes io.github.jayneeshdivecha.matching.bench.Benchmark
```

The order flow is 70% limit orders clustered around a mid price (so many of
them cross and trade), 25% cancels and 5% market orders. There is a warm-up run
first so the JIT compiler has optimised the code. One run on a small cloud
Linux VM (Java 21, single thread) gave:

| Metric | Result |
|:--|--:|
| Operations | 2,000,000 (1,054,685 trades) |
| Throughput | ~2.6 million operations/second |
| Latency p50 / p99 / p99.9 | 182 ns / 1.4 µs / 5.6 µs |

This is a simple timing loop, not a JMH benchmark, so treat the figures as
indicative. They will vary by machine.

## Tests

`mvn verify` runs 36 JUnit 5 tests on every push through GitHub Actions:

- **Scenario tests** (`OrderBookTest`): price priority, time priority,
  partial fills, market orders, IOC, FOK, cancel from the middle of a queue,
  modify keeping or losing queue position, input validation.
- **Randomised test** (`OrderBookRandomisedTest`): 5 seeds × 20,000 random
  orders and cancels. After every step it checks that the book is never
  crossed (best bid < best ask), that no trade breaks the incoming order's
  limit price, that fill-or-kill is all-or-nothing and that no order trades more than its quantity.
- **CLI tests**: parsing, pounds-to-pence conversion, error handling.

## Limitations

- Single-threaded by design (like most real matching engines, which run each
  book on one thread fed by a queue). There is no networking or persistence:
  a production exchange would add a FIX/binary gateway, a journal for
  recovery, and market-data publishing.
- Rejects a duplicate id only while the original order is still resting.
- No self-trade prevention, auctions, stop orders or iceberg orders.
