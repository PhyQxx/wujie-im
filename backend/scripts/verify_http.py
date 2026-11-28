"""Verify a disposable backend on port 19083. Never point this at business data."""
import json, os, pathlib, re, subprocess, uuid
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
print('HTTP integration passed: concurrent dedup, monotonic unread cursor, private history/search isolation, message boundaries, robot ownership, privacy and forged group operator rejection')
