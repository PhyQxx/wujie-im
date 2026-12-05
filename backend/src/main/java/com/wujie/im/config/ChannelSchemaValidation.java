package com.wujie.im.config;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@DependsOnDatabaseInitialization
public class ChannelSchemaValidation implements InitializingBean {
    private final JdbcTemplate db;

    public ChannelSchemaValidation(JdbcTemplate db) {
        this.db = db;
    }

    @Override
    public void afterPropertiesSet() {
        try {
            db.queryForList("""
                    SELECT c.moderation_state, c.moderation_version, a.id, n.channel_admin_action_id
                    FROM channel c CROSS JOIN channel_admin_action a CROSS JOIN notification n
                    WHERE 1 = 0
                    """);
        } catch (BadSqlGrammarException error) {
            int code = error.getSQLException().getErrorCode();
            if (code != 1054 && code != 1146) throw error;
            throw new IllegalStateException(
                    "数据库缺少频道管理 V9 结构。请核对目标数据库并完成备份，再通过 Flyway 执行 V9 后启动。", error);
        }
    }
}
