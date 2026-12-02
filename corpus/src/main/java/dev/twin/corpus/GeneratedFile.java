package dev.twin.corpus;

import java.time.Instant;

/**
 * One corpus file and its manifest entry.
 *
 * @param receivedAt the receipt time twin sends with the file (X-Received-At), so cut-off cases replay as designed
 */
public record GeneratedFile(String name, String scenario, String messageId, Instant receivedAt, String xml) {}
