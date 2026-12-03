package com.wujie.im.migration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;
import org.flywaydb.core.Flyway;
import java.sql.DriverManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import com.fasterxml.jackson.databind.ObjectMapper;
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
  var flyway=Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load();
  assertEquals(3,flyway.migrate().migrationsExecuted);
  assertEquals(0,dbTemplate.queryForObject("SELECT COUNT(*) FROM sticker_pack",Integer.class));
  assertEquals(0,flyway.migrate().migrationsExecuted);
  var attachments=new DesktopAttachmentService(dbTemplate,new ObjectMapper(),null,null,"unused", 1024);
  var tx=new TransactionTemplate(new DataSourceTransactionManager(dataSource));
  tx.executeWithoutResult(status -> attachments.backfill());
  tx.executeWithoutResult(status -> attachments.backfill());
  assertEquals("旧附件.pdf", dbTemplate.queryForObject("SELECT name FROM message_asset WHERE message_id=1",String.class));
  try(var db=DriverManager.getConnection(url,"root",password);var statement=db.createStatement()) {
   statement.execute("INSERT INTO user(username) VALUES('preserved')");
   statement.execute("DROP TABLE flyway_schema_history");
   statement.execute("ALTER TABLE user DROP INDEX uk_user_sso_id, DROP COLUMN sso_id");
  }
  var upgrade=Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").baselineOnMigrate(true).baselineVersion("0").load();
  upgrade.migrate();
  assertEquals(0,upgrade.migrate().migrationsExecuted);
  try(var db=DriverManager.getConnection(url,"root",password);var statement=db.createStatement();var rows=statement.executeQuery("SELECT username,sso_id FROM user")) {
   assertTrue(rows.next());assertEquals("preserved",rows.getString(1));assertNull(rows.getString(2));
  }
 }
}
