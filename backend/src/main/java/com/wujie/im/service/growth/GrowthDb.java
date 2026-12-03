package com.wujie.im.service.growth;

import com.wujie.im.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Component;

import java.sql.Statement;
import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
class GrowthDb {
    final JdbcTemplate jdbc;

    <T> T one(String sql, RowMapper<T> mapper, Object... args) {
        return jdbc.query(sql, mapper, args).stream().findFirst().orElse(null);
    }

    Map<String, Object> row(String sql, Object... args) {
        List<Map<String, Object>> rows = jdbc.queryForList(sql, args);
        return rows.isEmpty() ? null : rows.get(0);
    }

    long number(String sql, Object... args) {
        Long value = one(sql, (rs, ignored) -> rs.getLong(1), args);
        return value == null ? 0 : value;
    }

    long insert(String sql, Object... args) {
        var keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < args.length; i++) statement.setObject(i + 1, args[i]);
            return statement;
        }, keys);
        return keys.getKey().longValue();
    }

    boolean active(long userId, boolean lock) {
        return number("SELECT id FROM user WHERE id=? AND status=1 AND deleted=0 AND COALESCE(role,'')<>'ROBOT'"
                + (lock ? " FOR UPDATE" : ""), userId) != 0;
    }

    void requireActive(long userId, boolean lock) {
        if (!active(userId, lock)) throw BusinessException.forbidden("账号不可用");
    }

    static String requestId(String value) {
        if (value == null || !value.matches("[a-zA-Z0-9:_-]{1,64}")) {
            throw BusinessException.badRequest("请求编号无效");
        }
        return value;
    }

    static String reason(String value) {
        if (value == null || value.isBlank() || value.length() > 256) {
            throw BusinessException.badRequest("请填写 1 至 256 字的原因");
        }
        return value.strip();
    }
}
