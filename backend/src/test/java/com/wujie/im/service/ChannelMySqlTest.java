package com.wujie.im.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wujie.im.entity.AiConfig;
import com.wujie.im.entity.ChannelJoinRequest;
import com.wujie.im.entity.Conversation;
import com.wujie.im.exception.BusinessException;
import com.wujie.im.mapper.ChannelJoinRequestMapper;
import com.wujie.im.mapper.ChannelMapper;
import com.wujie.im.service.growth.GrowthSettings;
import org.apache.ibatis.mapping.Environment;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.transaction.SpringManagedTransactionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.TimeZone;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

// 需要可丢弃的 MySQL：WUJIE_CHANNEL_TEST_MYSQL_URL，库名 wujie_channel_test。
// 覆盖只有真实库才能验证的行为：库会话时区与应用时区不一致时的时间窗口和时间戳，以及待处理队列的过滤。
class ChannelMySqlTest {
    private DriverManagerDataSource dataSource;
    private JdbcTemplate db;
    private TransactionTemplate tx;
    private SqlSessionTemplate session;
    private TimeZone previousZone;

    @BeforeEach
    void connect() {
        String url = System.getenv("WUJIE_CHANNEL_TEST_MYSQL_URL");
        assumeTrue(url != null && url.startsWith("jdbc:mysql://127.0.0.1:") && url.contains("/wujie_channel_test"),
                "Disposable MySQL URL required");
        dataSource = new DriverManagerDataSource(url, "root", System.getenv().getOrDefault("WUJIE_TEST_MYSQL_PASSWORD", ""));
        Flyway.configure().dataSource(dataSource).load().migrate();
        db = new JdbcTemplate(dataSource);
        tx = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        previousZone = TimeZone.getDefault();
        // 应用按 Asia/Shanghai 运行；库会话在各个用例里切到 UTC，依赖数据库时钟的窗口和时间戳会偏移 8 小时
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
    }

    @AfterEach
    void restoreZone() {
        if (previousZone != null) TimeZone.setDefault(previousZone);
    }

    @Test
    void metricsCountOnlyMessagesInsideTheApplicationClockWindow() {
        tx.executeWithoutResult(status -> {
            useUtcSession();
            long channel = channel(9101);
            long discussion = conversation(9103, channel);
            message(91001, discussion, 9102, "DISCUSSION", "七天四小时前的讨论", LocalDateTime.now().minusDays(7).minusHours(4));
            message(91002, discussion, 9102, "DISCUSSION", "窗口内的讨论", LocalDateTime.now().minusDays(6).minusHours(20));
            long sender = conversation(9102, channel);
            long reader = conversation(9104, channel);
            db.update("INSERT INTO user(id,username) VALUES (?, '时区验收读者')", 9104);
            db.update("INSERT INTO channel_member(channel_id,user_id,role) VALUES (?,?,'MEMBER')", channel, 9104);
            message(91003, sender, 9102, "BROADCAST", "已读的旧广播", LocalDateTime.now().minusDays(7).minusHours(4));
            long read = message(91004, sender, 9102, "BROADCAST", "已读的新广播", LocalDateTime.now().minusDays(6).minusHours(20));
            db.update("INSERT INTO message_read(user_id,conversation_id,stream,last_read_id) VALUES (?,?,'BROADCAST',?)", 9104, reader, read);
            var service = new ChannelMetricsService(db, mock(ChannelService.class));

            var week = service.metrics(channel, 9104, 7);

            assertEquals(1, week.discussionMessages());
            assertEquals(1, week.broadcastReads());
            status.setRollbackOnly();
        });
    }

    @Test
    void summaryRejectsADiscussionOlderThanADayByTheApplicationClock() {
        tx.executeWithoutResult(status -> {
            useUtcSession();
            long channel = channel(9201);
            long discussion = conversation(9202, channel);
            message(92001, discussion, 9202, "DISCUSSION", "二十八小时前的讨论", LocalDateTime.now().minusHours(28));
            var engine = mock(DesktopSummaryService.class);
            when(engine.configured()).thenReturn(new AiConfig());

            var error = assertThrows(BusinessException.class, () -> summary(channel, engine).generate(channel, 9202, "stale"));

            assertEquals(400, error.getCode());
            verify(engine, never()).generate(anyLong(), any(), anyList(), any(), any());
            status.setRollbackOnly();
        });
    }

    @Test
    void summaryReceivesOnlyDiscussionsInsideTheApplicationClockDay() {
        tx.executeWithoutResult(status -> {
            useUtcSession();
            long channel = channel(9201);
            long discussion = conversation(9202, channel);
            message(92001, discussion, 9202, "DISCUSSION", "二十八小时前的讨论", LocalDateTime.now().minusHours(28));
            long fresh = message(92002, discussion, 9202, "DISCUSSION", "二十三小时前的讨论", LocalDateTime.now().minusHours(23));
            var engine = mock(DesktopSummaryService.class);
            when(engine.configured()).thenReturn(new AiConfig());
            when(engine.generate(anyLong(), any(), anyList(), any(), any())).thenReturn(new DesktopSummaryService.Summary(
                    List.of(new DesktopSummaryService.Section("要点", List.of(Long.toString(fresh)))), List.of(), List.of()));

            var published = summary(channel, engine).generate(channel, 9202, "fresh");

            assertEquals("要点", published.summary().points().get(0).text());
            verify(engine).generate(eq(9202L), any(),
                    eq(List.of(new DesktopSummaryService.Source(Long.toString(fresh), "二十三小时前的讨论"))), any(), any());
            status.setRollbackOnly();
        });
    }

    @Test
    void adminQueueListsOnlyPendingRequestsAndClosesThemWithApplicationTimestamps() {
        tx.executeWithoutResult(status -> {
            useUtcSession();
            var requests = session().getMapper(ChannelJoinRequestMapper.class);
            var channels = session().getMapper(ChannelMapper.class);
            long channel = channel(9301);
            LocalDateTime appliedAt = LocalDateTime.now().minusMinutes(10).truncatedTo(ChronoUnit.SECONDS);
            request(93001, channel, 9302, "PENDING", 0, appliedAt);
            request(93002, channel, 9303, "PENDING", 0, appliedAt.plusMinutes(5));
            request(93003, channel, 9304, "AGREED", 0, appliedAt);
            request(93004, channel, 9305, "REJECTED", 0, appliedAt);
            request(93005, channel, 9306, "INVITED", 0, appliedAt);
            request(93006, channel, 9307, "WITHDRAWN", 0, appliedAt);
            request(93007, channel, 9308, "CANCELLED", 1, appliedAt);
            var service = new ChannelService();
            ReflectionTestUtils.setField(service, "channelJoinRequestMapper", requests);
            Supplier<List<Long>> queue = () -> service.getJoinRequests(channel).stream().map(ChannelJoinRequest::getId).toList();
            assertEquals(List.of(93002L, 93001L), queue.get(), "队列只列 PENDING，新的在前");

            LocalDateTime invitedAt = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);
            requests.closeJoinedByInvite(channel, 9302L, invitedAt);
            assertEquals("INVITED", requestStatus(93001));
            assertEquals(invitedAt, requestUpdated(93001));
            assertEquals(List.of(93002L), queue.get());

            LocalDateTime closedAt = invitedAt.plusMinutes(5);
            requests.closeForChannel(channel, closedAt);
            assertEquals("CANCELLED", requestStatus(93002));
            assertEquals(closedAt, requestUpdated(93002));
            assertEquals("INVITED", requestStatus(93001));
            assertEquals(invitedAt, requestUpdated(93001));
            assertTrue(queue.get().isEmpty());
            assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM channel_join_request WHERE channel_id=? AND deleted=0", Integer.class, channel));

            channels.updateModeration(channel, "SUSPENDED", closedAt);
            assertEquals("SUSPENDED", db.queryForObject("SELECT moderation_state FROM channel WHERE id=?", String.class, channel));
            assertEquals(closedAt, channelUpdated(channel));
            channels.dissolve(channel, closedAt.plusMinutes(1));
            assertEquals(1, db.queryForObject("SELECT deleted FROM channel WHERE id=?", Integer.class, channel));
            assertEquals(closedAt.plusMinutes(1), channelUpdated(channel));
            status.setRollbackOnly();
        });
    }

    private ChannelDiscussionSummaryService summary(long channel, DesktopSummaryService engine) {
        var channels = mock(ChannelService.class);
        var conversation = new Conversation();
        conversation.setType("CHANNEL");
        conversation.setTypeId(channel);
        when(channels.getChannelConversation(9202L, channel)).thenReturn(conversation);
        return new ChannelDiscussionSummaryService(channels, engine, new GrowthSettings(true, "https://im.example"),
                db, new NamedParameterJdbcTemplate(dataSource), new ObjectMapper(), tx.getTransactionManager());
    }

    private SqlSessionTemplate session() {
        if (session == null) {
            var configuration = new MybatisConfiguration();
            configuration.setEnvironment(new Environment("test", new SpringManagedTransactionFactory(), dataSource));
            configuration.addMapper(ChannelJoinRequestMapper.class);
            configuration.addMapper(ChannelMapper.class);
            session = new SqlSessionTemplate(new MybatisSqlSessionFactoryBuilder().build(configuration));
        }
        return session;
    }

    // 库会话设为 UTC，并确认它确实与应用时钟不同，否则用例无法暴露问题
    private void useUtcSession() {
        db.execute("SET time_zone = '+00:00'");
        LocalDateTime database = db.queryForObject("SELECT CURRENT_TIMESTAMP", LocalDateTime.class);
        assertTrue(Duration.between(database, LocalDateTime.now()).abs().toHours() >= 7,
                "数据库会话时区应为 UTC，实际 " + database);
    }

    private long channel(long id) {
        db.update("INSERT INTO channel(id,name,type,deleted) VALUES (?, '时区验收', 'PUBLIC', 0)", id);
        return id;
    }

    private long conversation(long user, long channel) {
        db.update("INSERT INTO conversation(type,type_id,user_id) VALUES ('CHANNEL', ?, ?)", channel, user);
        return db.queryForObject("SELECT id FROM conversation WHERE type='CHANNEL' AND type_id=? AND user_id=?", Long.class, channel, user);
    }

    private long message(long id, long conversation, long sender, String stream, String content, LocalDateTime created) {
        db.update("INSERT INTO message(id,conversation_id,sender_id,content,content_type,stream,create_time) VALUES (?,?,?,?,'TEXT',?,?)",
                id, conversation, sender, content, stream, created);
        return id;
    }

    private void request(long id, long channel, long user, String state, int deleted, LocalDateTime created) {
        db.update("INSERT INTO channel_join_request(id,channel_id,user_id,status,deleted,create_time) VALUES (?,?,?,?,?,?)",
                id, channel, user, state, deleted, created);
    }

    private String requestStatus(long id) {
        return db.queryForObject("SELECT status FROM channel_join_request WHERE id=?", String.class, id);
    }

    private LocalDateTime requestUpdated(long id) {
        return db.queryForObject("SELECT update_time FROM channel_join_request WHERE id=?", LocalDateTime.class, id);
    }

    private LocalDateTime channelUpdated(long id) {
        return db.queryForObject("SELECT update_time FROM channel WHERE id=?", LocalDateTime.class, id);
    }
}
