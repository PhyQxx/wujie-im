"""Run mapper SQL checks against a disposable MySQL 8 container (no remote database)."""
import ast
import html
import pathlib
import re
import subprocess
import time
import uuid

name = 'wujie-sql-' + uuid.uuid4().hex[:10]

def sql(statement):
    return subprocess.check_output(['docker', 'exec', '-i', name, 'mysql', '-uroot', '-N', '-B', 'wujie_verify'], input=statement, text=True).strip()

try:
    subprocess.run(['docker', 'run', '-d', '--name', name, '--tmpfs', '/var/lib/mysql', '-e', 'MYSQL_ALLOW_EMPTY_PASSWORD=yes', '-e', 'MYSQL_DATABASE=wujie_verify', 'mysql:8'], check=True, stdout=subprocess.DEVNULL)
    for _ in range(60):
        probe = subprocess.run(['docker', 'exec', name, 'mysqladmin', 'ping', '-uroot'], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        if probe.returncode == 0:
            try:
                sql('SELECT 1;')
                break
            except subprocess.CalledProcessError:
                pass
        time.sleep(1)
    else:
        raise RuntimeError('MySQL startup timed out')
    sql('''
    CREATE TABLE conversation (id BIGINT PRIMARY KEY, user_id BIGINT, type VARCHAR(10), type_id BIGINT, deleted INT DEFAULT 0, history_cleared_through BIGINT DEFAULT 0);
    CREATE TABLE message (id BIGINT PRIMARY KEY, conversation_id BIGINT, sender_id BIGINT, meta TEXT, deleted INT DEFAULT 0, recall INT DEFAULT 0);
    CREATE TABLE message_read (user_id BIGINT, conversation_id BIGINT, last_read_id BIGINT);
    INSERT INTO conversation (id,user_id,type,type_id,deleted) VALUES (1,10,'SINGLE',20,0),(2,20,'SINGLE',10,0),(3,20,'SINGLE',30,0),(4,10,'GROUP',100,0),(5,20,'GROUP',100,0),(6,20,'GROUP',200,0);
    INSERT INTO message (id,conversation_id,sender_id,meta) VALUES (1,2,20,'{"clientMsgId":"a"}'),(2,3,20,'broken'),(3,1,10,'{}'),(4,5,20,'{}'),(5,6,20,'{}');
    ''')
    mapper = (pathlib.Path(__file__).resolve().parents[1] / 'src/main/java/com/wujie/im/mapper/MessageMapper.java').read_text()
    def query_for(method):
        end = mapper.index(method + '(')
        start = mapper.rfind('@org.apache.ibatis.annotations.Select(', 0, end)
        annotation = mapper[start:end]
        if '"""' in annotation:
            return annotation.split('"""')[1]
        return ''.join(ast.literal_eval(part) for part in re.findall(r'"(?:\\.|[^"\\])*"', annotation))
    unread, dedup = query_for('countUnread'), query_for('findClientMessage')
    assert sql(unread.replace('#{conversationId}', '1')) == '1', 'Unrelated private chat leaked into unread count'
    assert sql(unread.replace('#{conversationId}', '4')) == '1', 'Other group leaked into unread count'
    sql('INSERT INTO message_read VALUES (10,1,1);')
    assert sql(unread.replace('#{conversationId}', '1')) == '0'
    sql('INSERT INTO message (id,conversation_id,sender_id,meta) VALUES (6,2,20,\'{}\');')
    assert sql(unread.replace('#{conversationId}', '1')) == '1', 'New message after read cursor was lost'
    query = dedup.replace('#{conversationId}', '2').replace('#{senderId}', '20').replace('#{clientMsgId}', "'a'")
    assert sql(query).split('\t')[0] == '1', 'Existing client ID not found'
    assert sql(query.replace("'a'", "'missing'")) == ''
    sql("ALTER TABLE message ADD content TEXT, ADD content_type VARCHAR(20), ADD status VARCHAR(20), ADD reply_id BIGINT, ADD create_time DATETIME, ADD update_time DATETIME;")
    sql("CREATE TABLE group_member (group_id BIGINT, user_id BIGINT, deleted INT); INSERT INTO group_member VALUES(100,10,0);")
    sql('''
    CREATE TABLE `user` (id BIGINT PRIMARY KEY, username VARCHAR(64), role VARCHAR(20), deleted INT DEFAULT 0);
    CREATE TABLE user_profile (id BIGINT PRIMARY KEY, user_id BIGINT, nickname VARCHAR(64), avatar VARCHAR(64));
    INSERT INTO `user` VALUES (10,'u10','USER',0),(20,'u20','USER',0),(30,'u30','USER',0),(40,'bot','ROBOT',0),(60,'u60','USER',0);
    INSERT INTO user_profile VALUES (1,10,'Owner','a1'),(2,20,'Alice','a2'),(3,30,'Charlie','a3'),(4,30,'Charlie2','a3b');
    INSERT INTO conversation (id,user_id,type,type_id,deleted) VALUES (7,30,'GROUP',100,0);
    INSERT INTO group_member VALUES (100,20,0),(100,30,0),(100,40,0),(100,50,1),(100,60,0);
    INSERT INTO message_read VALUES (20,5,60),(30,7,10);
    ''')
    receipt = query_for('selectGroupReadWatermarks').replace('#{groupId}', '100')
    rows = {int(line.split('\t')[0]): line.split('\t') for line in sql(receipt).splitlines()}
    assert set(rows) == {10, 20, 30, 60}, f'Group read receipt membership incorrect: {set(rows)}'
    assert rows[20][1:4] == ['Alice', 'a2', '60'], f'Read member watermark wrong: {rows[20]}'
    assert rows[30][1:4] == ['Charlie', 'a3', '10'], f'Duplicate profile rows must pick MIN(id): {rows[30]}'
    assert rows[10][3] == '0' and rows[60][3] == '0', f'Members without read cursor default to 0: {rows[10]} {rows[60]}'
    assert rows[60][1] == 'u60', 'Nickname falls back to username when profile missing'
    search = mapper.split('"""')[1]
    search = html.unescape(re.sub(r'<if.*?</if>', '', search, flags=re.S).replace('<script>', '').replace('</script>', '').replace('#{userId}', '10'))
    ids = {int(line.split('\t')[0]) for line in sql(search).splitlines()}
    assert ids == {1,3,4,6}, f'Global search scope incorrect: {ids}'
    sql('UPDATE group_member SET deleted=1;')
    ids = {int(line.split('\t')[0]) for line in sql(search).splitlines()}
    assert ids == {1,3,6}, f'Former member can still search group: {ids}'
    sql('UPDATE conversation SET history_cleared_through=3 WHERE id=1;')
    assert {int(line.split('\t')[0]) for line in sql(search).splitlines()} == {6}
    print('MySQL 8 mapper checks passed: private/group isolation, read cursor, new unread and dedup lookup')
finally:
    subprocess.run(['docker', 'rm', '-f', name], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
