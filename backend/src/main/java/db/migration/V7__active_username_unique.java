package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.SQLException;

public class V7__active_username_unique extends BaseJavaMigration {
    @Override
    public void migrate(Context context) throws SQLException {
        try (var statement = context.getConnection().createStatement()) {
            try (var existing = statement.executeQuery("""
                    SELECT COUNT(*) FROM information_schema.statistics
                    WHERE table_schema=DATABASE() AND table_name='user' AND index_name='uk_user_active_username'
                    """)) {
                existing.next();
                if (existing.getInt(1) > 0) return;
            }
            try (var conflict = statement.executeQuery("""
                    SELECT MIN(id) FROM `user` WHERE deleted=0 AND COALESCE(role,'')<>'ROBOT' AND username IS NOT NULL
                    GROUP BY username HAVING COUNT(*)>1 LIMIT 1
                    """)) {
                if (conflict.next()) {
                    throw new SQLException("发现同名未删除账号，请先核对用户 ID " + conflict.getLong(1) + " 的重复记录");
                }
            }
            String collation;
            try (var metadata = statement.executeQuery("""
                    SELECT COLLATION_NAME FROM information_schema.columns
                    WHERE table_schema=DATABASE() AND table_name='user' AND column_name='username'
                    """)) {
                if (!metadata.next()) throw new SQLException("缺少用户名称列");
                collation = metadata.getString(1);
            }
            if (collation == null || !collation.matches("[a-zA-Z0-9_]+")) {
                throw new SQLException("无效的用户名称排序规则");
            }
            String charset = collation.substring(0, collation.indexOf('_'));
            statement.executeUpdate("""
                    ALTER TABLE `user` ADD COLUMN active_username VARCHAR(512)
                    CHARACTER SET %s COLLATE %s GENERATED ALWAYS AS
                    (CASE WHEN deleted=0 AND COALESCE(role,'')<>'ROBOT' THEN username ELSE NULL END) STORED,
                    ADD UNIQUE INDEX uk_user_active_username (active_username)
                    """.formatted(charset, collation));
        }
    }
}
