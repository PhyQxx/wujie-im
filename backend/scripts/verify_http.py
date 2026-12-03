"""Verify a disposable backend on port 19083. Never point this at business data."""
import json, os, pathlib, re, subprocess, time, uuid
from urllib.request import Request, urlopen
from urllib.error import HTTPError
from concurrent.futures import ThreadPoolExecutor
assert os.getenv('WUJIE_RUN_ISOLATED_HTTP_TESTS') == '1', 'Set explicit opt-in for the disposable backend'
BASE='http://127.0.0.1:19083/api'
source=(pathlib.Path(__file__).resolve().parents[1]/'src/main/java/com/wujie/im/util/AesUtil.java').read_text()
key=re.search(r'SECRET_KEY = "([^"]+)"',source)[1][:32].encode().hex()
def api(path, token=None, body=None, method=None):
    headers={'Content-Type':'application/json'}
    if token: headers['Authorization']='Bearer '+token
    request=Request(BASE+path, data=json.dumps(body).encode() if body is not None else None, headers=headers, method=method or ('POST' if body is not None else 'GET'))
    try:
        with urlopen(request,timeout=20) as response: result=json.load(response)
    except HTTPError as error: result=json.load(error)
    if path.startswith(('/message','/conversation','/group','/robot')) and isinstance(result.get('data'),str):
        value=subprocess.check_output(['openssl','enc','-d','-aes-256-cbc','-K',key,'-iv',b'1234567890123456'.hex(),'-a','-A'],input=result['data'],text=True,stderr=subprocess.DEVNULL)
        result['data']=json.loads(value)
    return result

def success(result):
    assert result['code']==200, (result.get('code'),result.get('msg'))
    return result.get('data')
users=[]
for label in ['a','b','c']:
    username='verify_'+label+'_'+uuid.uuid4().hex[:8]
    success(api('/auth/register',body={'username':username,'password':'IntegrationOnly!123','nickname':label}))
    users.append(success(api('/auth/login',body={'username':username,'password':'IntegrationOnly!123'})))
a,b,c=users
at,bt,ct=[u['accessToken'] for u in users]
aid,bid,cid=[int(u['userId']) for u in users]
ab=success(api('/conversation/single',at,{'otherUserId':bid}))['id']
ba=success(api('/conversation/single',bt,{'otherUserId':aid}))['id']
bc=success(api('/conversation/single',bt,{'otherUserId':cid}))['id']
assert api(f'/conversation/{ab}/messages',ct)['code']!=200
body={'conversationId':ab,'content':'idempotent','contentType':'TEXT','meta':json.dumps({'clientMsgId':str(uuid.uuid4())})}
with ThreadPoolExecutor(max_workers=2) as pool:
    messages=list(pool.map(lambda _:success(api('/message/send',at,body)), range(2)))
assert messages[0]['id']==messages[1]['id'], 'Duplicate message inserted'
# Reading an older cursor must preserve newer unread messages.
newer=success(api('/message/send',at,{'conversationId':ab,'content':'after-cursor','contentType':'TEXT'}))
success(api('/message/read',bt,{'conversationId':ba,'messageId':messages[0]['id']},'PUT'))
row=next(row for row in success(api(f'/conversation/list/{bid}',bt)) if row['id']==ba)
assert row['unreadCount']==1 and row['firstUnreadId']==newer['id']
success(api('/message/read',bt,{'conversationId':ba,'messageId':newer['id']},'PUT'))
success(api('/message/read',bt,{'conversationId':ba,'messageId':messages[0]['id']},'PUT'))
row=next(row for row in success(api(f'/conversation/list/{bid}',bt)) if row['id']==ba)
assert row['unreadCount']==0, 'Read cursor moved backward'
foreign=success(api('/message/send',bt,{'conversationId':bc,'content':'private-bc','contentType':'TEXT'}))
history=success(api(f'/conversation/{ab}/messages',at))
assert all(row['content']!='private-bc' for row in history), 'Private histories mixed'
assert api('/message/read',at,{'conversationId':ab,'messageId':foreign['id']},'PUT')['code']!=200
assert api('/message/send',at,{'conversationId':ab,'content':'bad reply','replyId':foreign['id'],'contentType':'TEXT'})['code']!=200
assert all(row['content']!='private-bc' for row in success(api('/message/search-all',at)))
sync_path = '/conversation/personal-state/sync'
def sync(token, *changes):
    return success(api(sync_path, token, {'changes': changes}))

def edit(operation, conversation_id, **values):
    return {'id': uuid.uuid4().hex, 'operation': operation, 'conversationId': conversation_id, **values}

original = edit('PREFERENCE', ab, preferences={'pinned': True, 'draft': 'old draft'})
sync(at, original, edit('PREFERENCE', ab, preferences={'draft': 'new draft'}))
assert sync(at, original, edit('PREFERENCE', ab, initial=True, preferences={'draft': 'older browser'}))['preferences'][str(ab)] == {'draft': 'new draft', 'pinned': True}
sync(bt, edit('PREFERENCE', ab, preferences={'pinned': False}), edit('SAVE', ba, messageId=foreign['id'], todo=True))
assert sync(bt) == {'preferences': {}, 'saved': []}, 'Accepted another account’s conversation or unrelated message'
assert sync(at)['preferences'][str(ab)]['pinned'] is True
saved_id = messages[0]['id']
snapshot = sync(bt, edit('SAVE', ba, messageId=saved_id, todo=True, done=True, initial=True))
assert snapshot['saved'][0]['done'] is True and snapshot['saved'][0]['message']['id'] == saved_id
assert not sync(at)['saved'], 'Another account can see a saved message'
sync(bt, edit('REMOVE', ba, messageId=saved_id, todo=True))
assert not sync(bt, edit('SAVE', ba, messageId=saved_id, todo=True, initial=True))['saved'], 'Legacy import restored a removed item'
visibility = f'/conversation/{ba}/visibility'
assert api(visibility + '?visibility=DELETED', ct, method='PUT')['code'] == 403
success(api(visibility + '?visibility=CLOSED', bt, method='PUT'))
assert all(row['id'] != ba for row in success(api(f'/conversation/list/{bid}', bt)))
closed = next(row for row in success(api(f'/conversation/list/{bid}?includeClosed=true', bt)) if row['id'] == ba)
assert closed['visibility'] == 'CLOSED'
assert any(row['id'] == saved_id for row in success(api(f'/conversation/{ba}/messages', bt)))
success(api(visibility + '?visibility=OPEN', bt, method='PUT'))
sync(bt, edit('SAVE', ba, messageId=saved_id))
assert sync(bt)['saved']
success(api(visibility + '?visibility=DELETED', bt, method='PUT'))
assert all(row['id'] != ba for row in success(api(f'/conversation/list/{bid}?includeClosed=true', bt)))
assert not success(api(f'/conversation/{ba}/messages', bt))
assert not success(api(f'/message/list/{ba}', bt))
assert not success(api(f'/message/search?conversationId={ba}&keyword=idempotent', bt))
assert not success(api('/message/search-all?keyword=idempotent', bt))
assert not sync(bt)['saved']
if success(api('/desktop/available', bt)):
    assert api(f'/desktop/context/{ba}/{saved_id}', bt)['code'] == 403
    assert not success(api(f'/desktop/search?category=MESSAGE&conversationId={ba}&q=idempotent', bt))['items']
assert any(row['id'] == saved_id for row in success(api(f'/conversation/{ab}/messages', at)))
reply = success(api('/message/send', at, {'conversationId': ab, 'content': 'after-delete', 'replyId': saved_id}))
for _ in range(30):
    if any(row['id'] == ba and row['lastMessageId'] == reply['id']
           for row in success(api(f'/conversation/list/{bid}', bt))):
        break
    time.sleep(0.1)
else:
    raise AssertionError('Incoming message did not reopen the deleted conversation')
remaining = success(api(f'/conversation/{ba}/messages', bt))
assert [row['id'] for row in remaining] == [reply['id']]
assert not remaining[0].get('replyContent')
robot=success(api('/robot/create',at,{'name':'test-bot-'+uuid.uuid4().hex[:6],'type':'AI'}))
assert api(f'/robot/{robot["id"]}',bt,{'name':'hijacked'},'PUT')['code']!=200
success(api('/user/preferences',bt,{'allowPm':False,'showOnline':False},'PUT'))
username='verify_d_'+uuid.uuid4().hex[:8]
success(api('/auth/register',body={'username':username,'password':'IntegrationOnly!123'}))
dt=success(api('/auth/login',body={'username':username,'password':'IntegrationOnly!123'}))['accessToken']
assert api('/conversation/single',dt,{'otherUserId':bid})['code']!=200
assert success(api(f'/user/{bid}',at))['userStatus']=='OFFLINE'
group=success(api('/group/create',at,{'name':'isolated-group','type':'PUBLIC'}))
gid=group['id']
assert api(f'/group/mute-all/{gid}?mute=true&operatorId={aid}',bt,{},'PUT')['code']!=200
success(api(f'/group/invite/{gid}?inviterId={aid}', at, {'userIds': [bid]}))
ag = success(api('/conversation/group', at, {'groupId': gid}))['id']
bg = success(api('/conversation/group', bt, {'groupId': gid}))['id']
group_message = success(api('/message/send', at, {'conversationId': ag, 'content': 'group-history'}))['id']
success(api(f'/conversation/{bg}/visibility?visibility=CLOSED', bt, method='PUT'))
assert [row['id'] for row in success(api(f'/conversation/{bg}/messages', bt))] == [group_message]
success(api(f'/conversation/{bg}/visibility?visibility=DELETED', bt, method='PUT'))
assert not success(api(f'/conversation/{bg}/messages', bt))
assert [row['id'] for row in success(api(f'/conversation/{ag}/messages', at))] == [group_message]
print('HTTP integration passed: conversation visibility and deletion, concurrent dedup, unread cursors, message access, personal chat sync, privacy and group permissions')
