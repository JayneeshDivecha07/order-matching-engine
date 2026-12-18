package io.github.jayneeshdivecha.matching.bench;

import io.github.jayneeshdivecha.matching.Order;
import io.github.jayneeshdivecha.matching.OrderBook;
import io.github.jayneeshdivecha.matching.Side;
import java.util.Arrays;
import java.util.Random;

/**
 * Rough throughput and latency benchmark.
 *
 * <pre>mvn -q package &amp;&amp; java -cp target/classes io.github.jayneeshdivecha.matching.bench.Benchmark</pre>
 *
 * <p>Order flow: 70% limit orders priced around a mid of 10,000 ticks (so
 * many cross and trade), 25% cancels of earlier orders, 5% market orders.
 * The orders are generated up front so the timed loop measures only the book.
 * The JVM is warmed up first so the JIT compiler has optimised the hot code.
 * This is a simple harness, not JMH, so treat the numbers as indicative.
 */
public final class Benchmark {
    private static final int WARMUP_OPERATIONS = 1_000_000;
    private static final int MEASURED_OPERATIONS = 2_000_000;

    private record Operation(Order order, long cancelId) {
    }

    public static void main(String[] args) {
        run(generate(WARMUP_OPERATIONS, 1), false);
        run(generate(MEASURED_OPERATIONS, 2), true);
    }

    private static Operation[] generate(int count, long seed) {
        Random random = new Random(seed);
        Operation[] operations = new Operation[count];
        for (int i = 0; i < count; i++) {
            long id = i + 1;
            int kind = random.nextInt(100);
            Side side = random.nextBoolean() ? Side.BUY : Side.SELL;
            long quantity = 1 + random.nextInt(500);
            if (kind < 70) {
                long offset = (long) (random.nextGaussian() * 20);
                long price = side == Side.BUY ? 10_000 - 5 + offset : 10_000 + 5 + offset;
                operations[i] = new Operation(Order.limit(id, side, price, quantity), 0);
            } else if (kind < 95 && i > 0) {
                operations[i] = new Operation(null, 1 + random.nextInt(i));
            } else {
                operations[i] = new Operation(Order.market(id, side, quantity), 0);
            }
        }
        return operations;
    }

    private static void run(Operation[] operations, boolean report) {
        OrderBook book = new OrderBook();
        long[] latencies = new long[operations.length];
        long trades = 0;
        long start = System.nanoTime();
        for (int i = 0; i < operations.length; i++) {
            Operation op = operations[i];
            long t0 = System.nanoTime();
            if (op.order() != null) {
                trades += book.submit(op.order()).trades().size();
            } else {
                book.cancel(op.cancelId());
            }
            latencies[i] = System.nanoTime() - t0;
        }
        long elapsed = System.nanoTime() - start;
        if (!report) {
            return;
        }
        Arrays.sort(latencies);
        System.out.printf("Operations:        %,d (%,d trades)%n", operations.length, trades);
        System.out.printf("Throughput:        %,.0f operations/second%n", operations.length / (elapsed / 1e9));
        System.out.printf("Latency p50:       %,d ns%n", latencies[latencies.length / 2]);
        System.out.printf("Latency p99:       %,d ns%n", latencies[(int) (latencies.length * 0.99)]);
        System.out.printf("Latency p99.9:     %,d ns%n", latencies[(int) (latencies.length * 0.999)]);
        System.out.printf("Resting at end:    %,d orders%n", book.restingOrderCount());
    }
}
