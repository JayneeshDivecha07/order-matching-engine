package io.github.jayneeshdivecha.matching.cli;

import io.github.jayneeshdivecha.matching.LevelView;
import io.github.jayneeshdivecha.matching.Order;
import io.github.jayneeshdivecha.matching.OrderBook;
import io.github.jayneeshdivecha.matching.OrderResult;
import io.github.jayneeshdivecha.matching.Side;
import io.github.jayneeshdivecha.matching.TimeInForce;
import io.github.jayneeshdivecha.matching.Trade;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A small interactive exchange, one order book per symbol. Type HELP for commands.
 *
 * <pre>java -jar target/order-matching-engine-1.0.0.jar</pre>
 *
 * Prices are typed in pounds (e.g. 101.25) and stored as whole pence.
 */
public final class ExchangeCli {
    private static final String HELP = """
            Commands:
              BUY  <symbol> <qty> <price> [GTC|IOC|FOK]   limit buy, e.g. BUY VOD 100 72.50
              SELL <symbol> <qty> <price> [GTC|IOC|FOK]   limit sell
              BUY  <symbol> <qty> MKT                     market buy
              SELL <symbol> <qty> MKT                     market sell
              CANCEL <symbol> <orderId>
              MODIFY <symbol> <orderId> <newQty> <newPrice>
              BOOK <symbol>                               show the top 5 levels
              QUIT""";

    private final Map<String, OrderBook> books = new HashMap<>();
    private final PrintStream out;
    private long nextOrderId = 1;

    public ExchangeCli(PrintStream out) {
        this.out = out;
    }

    public static void main(String[] args) throws IOException {
        ExchangeCli cli = new ExchangeCli(System.out);
        System.out.println("Order matching engine. Type HELP for commands.");
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        String line;
        System.out.print("> ");
        while ((line = in.readLine()) != null) {
            if (line.trim().equalsIgnoreCase("QUIT")) {
                break;
            }
            cli.handle(line);
            System.out.print("> ");
        }
    }

    /** Run one command line and print the outcome. */
    public void handle(String line) {
        String[] parts = line.trim().toUpperCase(Locale.ROOT).split("\\s+");
        try {
            switch (parts[0]) {
                case "BUY", "SELL" -> submit(parts);
                case "CANCEL" -> out.println(book(parts[1]).cancel(Long.parseLong(parts[2]))
                        ? "Cancelled " + parts[2] : "Order " + parts[2] + " is not resting");
                case "MODIFY" -> book(parts[1])
                        .modify(Long.parseLong(parts[2]), toPence(parts[4]), Long.parseLong(parts[3]))
                        .ifPresentOrElse(this::print, () -> out.println("Order " + parts[2] + " is not resting"));
                case "BOOK" -> printBook(book(parts[1]));
                case "HELP", "" -> out.println(HELP);
                default -> out.println("Unknown command. Type HELP.");
            }
        } catch (ArrayIndexOutOfBoundsException | IllegalArgumentException | ArithmeticException e) {
            out.println("Could not read that command: " + (e.getMessage() == null ? "missing values" : e.getMessage()));
        }
    }

    private void submit(String[] parts) {
        Side side = Side.valueOf(parts[0]);
        long quantity = Long.parseLong(parts[2]);
        long id = nextOrderId++;
        Order order = parts[3].equals("MKT")
                ? Order.market(id, side, quantity)
                : Order.limit(id, side, toPence(parts[3]), quantity,
                        parts.length > 4 ? TimeInForce.valueOf(parts[4]) : TimeInForce.GTC);
        print(book(parts[1]).submit(order));
    }

    private void print(OrderResult result) {
        for (Trade trade : result.trades()) {
            out.printf("  TRADE %d @ %s (buy #%d, sell #%d)%n",
                    trade.quantity(), toPounds(trade.price()), trade.buyOrderId(), trade.sellOrderId());
        }
        out.printf("Order #%d %s: %d of %d filled%n", result.order().id(), result.status(),
                result.order().filled(), result.order().quantity());
    }

    private void printBook(OrderBook book) {
        List<LevelView> asks = book.depth(Side.SELL, 5);
        out.println("      ASKS");
        for (int i = asks.size() - 1; i >= 0; i--) {
            out.printf("      %10s  %,8d  (%d)%n", toPounds(asks.get(i).price()), asks.get(i).quantity(), asks.get(i).orders());
        }
        out.println("      ----------------------");
        for (LevelView bid : book.depth(Side.BUY, 5)) {
            out.printf("      %10s  %,8d  (%d)%n", toPounds(bid.price()), bid.quantity(), bid.orders());
        }
        out.println("      BIDS");
    }

    private OrderBook book(String symbol) {
        return books.computeIfAbsent(symbol, s -> new OrderBook());
    }

    static long toPence(String pounds) {
        return new BigDecimal(pounds).movePointRight(2).longValueExact();
    }

    static String toPounds(long pence) {
        return BigDecimal.valueOf(pence).movePointLeft(2).toPlainString();
    }
}
