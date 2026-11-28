package com.wujie.im.migration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;
import org.flywaydb.core.Flyway;
import java.sql.DriverManager;
import static org.junit.jupiter.api.Assertions.*;
class MigrationTest {
 @Test void initializesAndUpgradesWithoutRemovingExistingUsers() throws Exception {
  String url=System.getenv("WUJIE_TEST_MYSQL_URL");
  Assumptions.assumeTrue(url!=null && url.startsWith("jdbc:mysql://127.0.0.1:") && url.contains("/wujie_verify"),"Disposable MySQL URL required");
  var flyway=Flyway.configure().dataSource(url,"root","").locations("classpath:db/migration").load();
  assertEquals(2,flyway.migrate().migrationsExecuted);
  assertEquals(0,flyway.migrate().migrationsExecuted);
  try(var db=DriverManager.getConnection(url,"root","");var statement=db.createStatement()) {
   statement.execute("INSERT INTO user(username) VALUES('preserved')");
   statement.execute("DROP TABLE flyway_schema_history");
   statement.execute("ALTER TABLE user DROP INDEX uk_user_sso_id, DROP COLUMN sso_id");
  }
  var upgrade=Flyway.configure().dataSource(url,"root","").locations("classpath:db/migration").baselineOnMigrate(true).baselineVersion("0").load();
  upgrade.migrate();
  assertEquals(0,upgrade.migrate().migrationsExecuted);
  try(var db=DriverManager.getConnection(url,"root","");var statement=db.createStatement();var rows=statement.executeQuery("SELECT username,sso_id FROM user")) {
   assertTrue(rows.next());assertEquals("preserved",rows.getString(1));assertNull(rows.getString(2));
  }
 }
}
