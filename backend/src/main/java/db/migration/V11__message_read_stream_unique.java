package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public class V11__message_read_stream_unique extends BaseJavaMigration {
    @Override
    public void migrate(Context context) throws SQLException {
        List<String> indexChanges = new ArrayList<>();
        boolean hasStreamKey = false;
        try (var statement = context.getConnection().createStatement()) {
            try (var indexes = statement.executeQuery("""
                    SELECT INDEX_NAME, GROUP_CONCAT(COALESCE(COLUMN_NAME, '<expression>') ORDER BY SEQ_IN_INDEX),
                           COUNT(SUB_PART)
                    FROM information_schema.statistics
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'message_read' AND NON_UNIQUE = 0
                    GROUP BY INDEX_NAME
                    """)) {
                while (indexes.next()) {
                    String columns = indexes.getString(2);
                    if ("user_id,conversation_id".equals(columns) || "conversation_id,user_id".equals(columns)) {
                        String indexName = indexes.getString(1).replace("`", "``");
                        indexChanges.add("DROP INDEX `" + indexName + "`");
                    } else if ("user_id,conversation_id,stream".equals(columns) && indexes.getInt(3) == 0) {
                        hasStreamKey = true;
                    }
                }
            }
            if (!hasStreamKey) {
                if (indexChanges.isEmpty()) {
                    // Some installations never had a unique key. Keep the highest cursor in each stream.
                    statement.executeUpdate("""
                            DELETE existing FROM message_read existing
                            JOIN (
                                SELECT id, ROW_NUMBER() OVER (
                                    PARTITION BY user_id, conversation_id, stream
                                    ORDER BY last_read_id DESC, id DESC
                                ) AS row_rank
                                FROM message_read WHERE user_id IS NOT NULL AND conversation_id IS NOT NULL
                            ) ranked ON ranked.id = existing.id
                            WHERE ranked.row_rank > 1
                            """);
                }
                indexChanges.add("ADD UNIQUE INDEX uk_message_read_user_conv_stream (user_id, conversation_id, stream)");
            }
            if (!indexChanges.isEmpty()) {
                statement.execute("ALTER TABLE message_read " + String.join(", ", indexChanges));
            }
        }
    }
}
