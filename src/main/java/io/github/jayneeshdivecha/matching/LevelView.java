package io.github.jayneeshdivecha.matching;

/** A read-only summary of one price level, for showing market depth. */
public record LevelView(long price, long quantity, int orders) {
}
