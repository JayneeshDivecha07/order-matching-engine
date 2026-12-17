package io.github.jayneeshdivecha.matching;

/** How long a limit order stays active. */
public enum TimeInForce {
    /** Good 'til cancelled: whatever does not trade now rests in the book. */
    GTC,
    /** Immediate or cancel: trade what you can now, cancel the rest. */
    IOC,
    /** Fill or kill: trade the whole quantity now, or nothing at all. */
    FOK
}
