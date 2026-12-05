package com.wujie.im.migration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wujie.im.config.ChannelSchemaValidation;
import com.wujie.im.service.DesktopAttachmentService;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;
class MigrationTest {
 @Test void initializesAndUpgradesWithoutRemovingExistingUsers() throws Exception {
  String url=System.getenv("WUJIE_TEST_MYSQL_URL");
  Assumptions.assumeTrue(url!=null && url.startsWith("jdbc:mysql://127.0.0.1:") && url.contains("/wujie_verify"),"Disposable MySQL URL required");
  String password=System.getenv().getOrDefault("WUJIE_TEST_MYSQL_PASSWORD","");
  var dataSource=new DriverManagerDataSource(url,"root",password);
  var v2=Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").target("2").load();
  assertEquals(2,v2.migrate().migrationsExecuted);
  var dbTemplate=new JdbcTemplate(dataSource);
  dbTemplate.update("INSERT INTO message(id,content_type,content,meta) VALUES(1,'FILE',?,?)",
          "https://example.invalid/test", "{\"filename\":\"旧附件.pdf\",\"size\":128}");
  dbTemplate.update("INSERT INTO user(username) VALUES('preserved')");
  dbTemplate.execute("DROP TABLE flyway_schema_history");
  dbTemplate.execute("ALTER TABLE user DROP INDEX uk_user_sso_id, DROP COLUMN sso_id");
  var upgrade=Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").target("2")
          .baselineOnMigrate(true).baselineVersion("0").load();
  upgrade.migrate();
  assertEquals(0,upgrade.migrate().migrationsExecuted);
  assertEquals(1,dbTemplate.queryForObject("SELECT COUNT(*) FROM user WHERE username='preserved' AND sso_id IS NULL",Integer.class));
  var v8=Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").target("8").load();
  assertEquals(6,v8.migrate().migrationsExecuted);
  dbTemplate.update("INSERT INTO channel(id,name,type,deleted) VALUES (1,'频道沿用','PUBLIC',0), (2,'已解散','PRIVATE',1)");
  dbTemplate.update("INSERT INTO notification(user_id,type,source_id) VALUES (1,'STICKER',1), (1,'STICKER',1)");
  var schema = new ChannelSchemaValidation(dbTemplate);
  assertTrue(assertThrows(IllegalStateException.class,schema::afterPropertiesSet).getMessage().contains("V9"));
  var v9=Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").target("9").load();
  assertEquals(1,v9.migrate().migrationsExecuted);
  assertDoesNotThrow(schema::afterPropertiesSet);
  assertEquals(1,dbTemplate.queryForObject("""
      SELECT COUNT(*) FROM channel WHERE id=1 AND deleted=0 AND moderation_state='ACTIVE' AND moderation_version=0
      """,Integer.class));
  assertEquals(1,dbTemplate.queryForObject("SELECT COUNT(*) FROM channel WHERE id=2 AND deleted=1",Integer.class));
  assertEquals(2,dbTemplate.queryForObject("SELECT COUNT(*) FROM notification WHERE source_id=1 AND channel_admin_action_id IS NULL",Integer.class));
  assertEquals(0,dbTemplate.queryForObject("SELECT COUNT(*) FROM sticker_pack",Integer.class));
  dbTemplate.update("UPDATE channel SET avatar=? WHERE id=1", "https://example.invalid/existing.png");
  var flyway=Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load();
  assertEquals(1,flyway.migrate().migrationsExecuted);
  assertEquals(0,dbTemplate.queryForObject("SELECT COUNT(*) FROM avatar_image",Integer.class));
  assertEquals("https://example.invalid/existing.png",
      dbTemplate.queryForObject("SELECT avatar FROM channel WHERE id=1",String.class));
  assertEquals(0,flyway.migrate().migrationsExecuted);
  var attachments=new DesktopAttachmentService(dbTemplate,new ObjectMapper(),null,null,"unused", 1024);
  var tx=new TransactionTemplate(new DataSourceTransactionManager(dataSource));
  tx.executeWithoutResult(status -> attachments.backfill());
  tx.executeWithoutResult(status -> attachments.backfill());
  assertEquals("旧附件.pdf", dbTemplate.queryForObject("SELECT name FROM message_asset WHERE message_id=1",String.class));
 }
}
