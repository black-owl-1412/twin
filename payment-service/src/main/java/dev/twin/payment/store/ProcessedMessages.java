package dev.twin.payment.store;

import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** The MsgIds already received, in table {@code processed_message}. Plain SQL: one table, one statement. */
@Repository
public class ProcessedMessages {

    private final JdbcTemplate jdbc;

    public ProcessedMessages(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Records a MsgId and says whether it was new. Insert-and-check is one statement: {@code ON CONFLICT DO NOTHING}
     * inserts 0 rows for a known MsgId. A separate SELECT then INSERT would let two simultaneous copies of the same
     * file both pass.
     */
    public boolean recordIfNew(String messageId, Instant receivedAt) {
        int inserted = jdbc.update(
                "INSERT INTO processed_message (msg_id, received_at) VALUES (?, ?) ON CONFLICT (msg_id) DO NOTHING",
                messageId,
                Timestamp.from(receivedAt));
        return inserted == 1;
    }
}
