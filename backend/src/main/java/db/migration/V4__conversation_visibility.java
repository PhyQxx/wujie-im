package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.Connection;
import java.sql.SQLException;

public class V4__conversation_visibility extends BaseJavaMigration {
    @Override
    public void migrate(Context context) throws SQLException {
        var connection = context.getConnection();
        addColumn(connection, "visibility", "VARCHAR(8) NOT NULL DEFAULT 'OPEN'");
        addColumn(connection, "history_cleared_through", "BIGINT NOT NULL DEFAULT 0");
    }

    private void addColumn(Connection connection, String column, String definition) throws SQLException {
        try (var query = connection.prepareStatement("""
                SELECT 1 FROM information_schema.columns
                WHERE table_schema=DATABASE() AND table_name='conversation' AND column_name=?
                """)) {
            query.setString(1, column);
            try (var rows = query.executeQuery()) {
                if (rows.next()) return;
            }
        }
        try (var statement = connection.createStatement()) {
            statement.execute("ALTER TABLE conversation ADD COLUMN " + column + " " + definition);
        }
    }
}
