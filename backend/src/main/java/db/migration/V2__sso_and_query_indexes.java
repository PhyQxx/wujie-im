package db.migration;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import java.sql.*;
public class V2__sso_and_query_indexes extends BaseJavaMigration {
 public void migrate(Context context) throws Exception {
  Connection db=context.getConnection();
  try(var query=db.prepareStatement("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='user' AND column_name='sso_id'")) {
   try(var rows=query.executeQuery()) {rows.next();if(rows.getInt(1)==0) execute(db,"ALTER TABLE `user` ADD COLUMN sso_id VARCHAR(64) NULL");}
  }
  index(db,"user","uk_user_sso_id","UNIQUE INDEX uk_user_sso_id (sso_id)");
  index(db,"conversation","ix_conversation_participants","INDEX ix_conversation_participants (user_id,type_id)");
  index(db,"message","ix_message_history","INDEX ix_message_history (conversation_id,id)");
  index(db,"message_read","ix_message_read_cursor","INDEX ix_message_read_cursor (user_id,conversation_id,last_read_id)");
  index(db,"group_member","ix_group_membership","INDEX ix_group_membership (group_id,user_id,deleted)");
 }
 private void index(Connection db,String table,String name,String definition) throws SQLException {
  try(var query=db.prepareStatement("SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name=? AND index_name=?")) {
   query.setString(1,table);query.setString(2,name);
   try(var rows=query.executeQuery()){rows.next();if(rows.getInt(1)==0)execute(db,"ALTER TABLE `"+table+"` ADD "+definition);}
  }
 }
 private void execute(Connection db,String sql) throws SQLException {try(var statement=db.createStatement()){statement.execute(sql);}}
}
