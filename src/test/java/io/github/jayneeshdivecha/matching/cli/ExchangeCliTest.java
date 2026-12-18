package io.github.jayneeshdivecha.matching.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class ExchangeCliTest {
    private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
    private final ExchangeCli cli = new ExchangeCli(new PrintStream(buffer, true, StandardCharsets.UTF_8));

    private String output() {
        return buffer.toString(StandardCharsets.UTF_8);
    }

    @Test
    void poundsConvertToWholePenceExactly() {
        assertEquals(7250, ExchangeCli.toPence("72.50"));
        assertEquals(10, ExchangeCli.toPence("0.1"));
        assertEquals("72.50", ExchangeCli.toPounds(7250));
        assertThrows(ArithmeticException.class, () -> ExchangeCli.toPence("1.005"));
    }

    @Test
    void crossingOrdersPrintATrade() {
        cli.handle("sell vod 100 72.50");
        cli.handle("buy vod 40 73");
        assertTrue(output().contains("TRADE 40 @ 72.50 (buy #2, sell #1)"), output());
        assertTrue(output().contains("Order #2 FILLED: 40 of 40 filled"), output());
    }

    @Test
    void symbolsHaveSeparateBooks() {
        cli.handle("SELL VOD 100 72.50");
        cli.handle("BUY BARC 100 80");
        assertTrue(output().contains("Order #2 RESTING"), output());
    }

    @Test
    void badInputIsReportedNotThrown() {
        cli.handle("BUY VOD");
        cli.handle("BUY VOD ten 72");
        cli.handle("DANCE");
        assertTrue(output().contains("Could not read that command"), output());
        assertTrue(output().contains("Unknown command"), output());
    }
}
