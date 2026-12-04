"""Channel feature smoke test against a disposable backend on port 19083. Never point this at business data."""
import json, os, pathlib, re, subprocess, uuid
from urllib.request import Request, urlopen
from urllib.error import HTTPError
assert os.getenv('WUJIE_RUN_ISOLATED_CHANNEL_TESTS') == '1', 'Set explicit opt-in for the disposable backend'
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

def denied(result):
    assert result['code']!=200, 'Expected rejection, got '+json.dumps(result)
    return result

def channels_for(token):
    return success(api('/channel/list',token))

def summary(token, channel_id):
    return next(row for row in channels_for(token) if row['id']==channel_id)

users=[]
for label in ['a','b','c','d']:
    username='chverify_'+label+'_'+uuid.uuid4().hex[:8]
    success(api('/auth/register',body={'username':username,'password':'IntegrationOnly!123','nickname':label}))
    users.append(success(api('/auth/login',body={'username':username,'password':'IntegrationOnly!123'})))
a,b,c,d=users
at,bt,ct,dt=[u['accessToken'] for u in users]
aid,bid,cid,did=[int(u['userId']) for u in users]

# AC-01 create channel: creator becomes owner
suffix=uuid.uuid4().hex[:6]
ch1=success(api('/channel',at,{'name':'公开频道'+suffix,'description':'smoke','type':'PUBLIC','needAudit':0}))
c1=ch1['id']
mine=summary(at,c1)
assert mine['role']=='OWNER' and mine['needAudit']==0

# AC-06 square search shows public channel with joined flag before/after joining
square=success(api('/channel/square?keyword='+suffix,dt))
row=next(row for row in square if row['id']==c1)
assert row['joined'] is False, 'Square must flag non-members'
assert success(api(f'/channel/{c1}/join',bt,{'reason':''}))=='JOINED'
assert success(api(f'/channel/{c1}/join',ct,{'reason':''}))=='JOINED'
assert success(api(f'/channel/{c1}/join',ct,{'reason':''}))=='ALREADY', 'Join must be idempotent'
row=next(row for row in success(api('/channel/square?keyword='+suffix,dt)) if row['id']==c1)
assert row['joined'] is False
assert success(api(f'/channel/{c1}/join',dt,{'reason':''}))=='JOINED'
row=next(row for row in success(api('/channel/square?keyword='+suffix,dt)) if row['id']==c1)
assert row['joined'] is True, 'Square must flag members'
base_unread=summary(bt,c1)['unreadCount']

# AC-02 broadcast: only owner/admin may publish
broadcast=success(api('/message/send',at,{'conversationId':mine['conversationId'],'content':'第一号公告','contentType':'TEXT','stream':'BROADCAST'}))
b_conv=summary(bt,c1)['conversationId']
denied(api('/message/send',bt,{'conversationId':b_conv,'content':'成员越权广播','contentType':'TEXT','stream':'BROADCAST'}))

# AC-03 discussion: any member may speak
discussion=success(api('/message/send',bt,{'conversationId':b_conv,'content':'普通成员也能讨论','contentType':'TEXT','stream':'DISCUSSION'}))
discussion2=success(api('/message/send',bt,{'conversationId':b_conv,'content':'讨论第二条','contentType':'TEXT','stream':'DISCUSSION'}))

# AC-07 unread semantics: broadcast feeds unreadCount, discussion only discussionUnread
b_row=summary(bt,c1)
assert b_row['unreadCount']==base_unread+1, 'Broadcast must raise channel unread'
a_row=summary(at,c1)
assert a_row['unreadCount']==0 and a_row['discussionUnread']==2, 'Discussion must not raise global unread'

# AC-08 read counts:水位线推进后增长，排除发送者本人
c_conv=summary(ct,c1)['conversationId']
success(api('/message/read',bt,{'conversationId':b_conv,'messageId':broadcast['id'],'stream':'BROADCAST'},'PUT'))
success(api('/message/read',ct,{'conversationId':c_conv,'messageId':broadcast['id'],'stream':'BROADCAST'},'PUT'))
assert summary(bt,c1)['unreadCount']==0, 'Opening broadcast tab clears unread'
a_hist=success(api(f"/conversation/{mine['conversationId']}/messages?stream=BROADCAST",at))
assert all(row['stream']=='BROADCAST' for row in a_hist), 'Broadcast history must be stream-pure'
target=next(row for row in a_hist if row['id']==broadcast['id'])
assert target['readCount']==2, 'Read count excludes sender and non-readers, got '+str(target.get('readCount'))

# AC-09 reactions: aggregate, unique per user, toggle off
success(api(f"/message/{broadcast['id']}/reaction",ct,{'emoji':'👍'}))
a_hist=success(api(f"/conversation/{mine['conversationId']}/messages?stream=BROADCAST",at))
target=next(row for row in a_hist if row['id']==broadcast['id'])
agg=next(a for a in target['reactions'] if a['emoji']=='👍')
assert agg['count']==1 and agg['userIds']==[cid], agg
success(api(f"/message/{broadcast['id']}/reaction",ct,{'emoji':'👍'}))
a_hist=success(api(f"/conversation/{mine['conversationId']}/messages?stream=BROADCAST",at))
target=next(row for row in a_hist if row['id']==broadcast['id'])
assert not [x for x in (target['reactions'] or []) if x['emoji']=='👍'], 'Toggle must remove reaction'

# AC-10 edit broadcast: owner edits, plain member denied
success(api(f"/message/{broadcast['id']}/edit",at,{'content':'第一号公告（修订）'},'PUT'))
a_hist=success(api(f"/conversation/{mine['conversationId']}/messages?stream=BROADCAST",at))
target=next(row for row in a_hist if row['id']==broadcast['id'])
assert target['content']=='第一号公告（修订）' and target['edited']==1
denied(api(f"/message/{broadcast['id']}/edit",ct,{'content':'hijack'},'PUT'))

# AC-14 recall: owner recalls others' discussion message; member cannot recall others' broadcast
success(api(f"/message/recall/{discussion2['id']}?userId=0",at,method='PUT'))
d_hist=success(api(f"/conversation/{summary(dt,c1)['conversationId']}/messages?stream=DISCUSSION",dt))
assert all(row['id']!=discussion2['id'] for row in d_hist), 'Recalled message must vanish from history'
assert all(row['stream']=='DISCUSSION' for row in d_hist), 'Discussion history must be stream-pure'
denied(api(f"/message/recall/{broadcast['id']}?userId=0",bt,method='PUT'))

# AC-04 join with audit: request, idempotent pending, agree/reject
ch2=success(api('/channel',at,{'name':'审批频道'+suffix,'type':'PUBLIC','needAudit':1}))
c2=ch2['id']
assert success(api(f'/channel/{c2}/join',ct,{'reason':'想加入'}))=='REQUESTED'
assert success(api(f'/channel/{c2}/join',ct,{'reason':'想加入'}))=='PENDING', 'Duplicate request must be idempotent'
requests=success(api(f'/channel/{c2}/joinRequests',at))
creq=next(row for row in requests if row['userId']==cid and row['status']=='PENDING')
success(api(f'/channel/joinRequest/{creq["id"]}/handle?action=AGREE',at,{}))
assert summary(ct,c2)['role']=='MEMBER'
assert success(api(f'/channel/{c2}/join',dt,{'reason':''}))=='REQUESTED'
dreq=next(row for row in success(api(f'/channel/{c2}/joinRequests',at)) if row['userId']==did)
success(api(f'/channel/joinRequest/{dreq["id"]}/handle?action=REJECT',at,{}))
assert all(row['id']!=c2 for row in channels_for(dt)), 'Rejected applicant must stay out'
denied(api(f'/channel/{c2}/joinRequests',bt))

# AC-05 invite-only: private channel hidden from square, join locked, invite link works
ch3=success(api('/channel',at,{'name':'私密频道'+suffix,'type':'PRIVATE','needAudit':0}))
c3=ch3['id']
assert all(row['id']!=c3 for row in success(api('/channel/square?keyword='+suffix,dt))), 'Private channel must be hidden from square'
denied(api(f'/channel/{c3}/join',ct,{'reason':''}))
code=summary(at,c3)['inviteCode']
assert code, 'Owner must see invite code'
preview=success(api(f'/channel/invite/{code}',ct))
assert preview['id']==c3
success(api(f'/channel/join/invite/{code}',ct,{}))
assert summary(ct,c3)['role']=='MEMBER'

# AC-15 clear history: deleting the channel conversation hides both streams for that user
ch6=success(api('/channel',at,{'name':'清史频道'+suffix,'type':'PUBLIC','needAudit':0}))
c6=ch6['id']
success(api(f'/channel/{c6}/join',bt,{'reason':''}))
b6=summary(bt,c6)['conversationId']
a6=summary(at,c6)['conversationId']
success(api('/message/send',at,{'conversationId':a6,'content':'before clear','contentType':'TEXT','stream':'BROADCAST'}))
success(api('/message/send',at,{'conversationId':a6,'content':'discussion before clear','contentType':'TEXT','stream':'DISCUSSION'}))
success(api(f'/conversation/{b6}/visibility?visibility=DELETED',bt,method='PUT'))
assert not success(api(f'/conversation/{b6}/messages?stream=BROADCAST',bt))
assert not success(api(f'/conversation/{b6}/messages?stream=DISCUSSION',bt))
assert success(api(f'/conversation/{a6}/messages?stream=BROADCAST',at)), 'Other members keep their history'

# AC-12 robot onboarding: add/remove robot as member
robot=success(api('/robot/create',at,{'name':'ch-bot-'+suffix,'type':'AI'}))
success(api(f'/channel/{c6}/robot',at,{'robotId':robot['id']}))
members=success(api(f'/channel/{c6}/members',at))
assert any(row['userRole']=='ROBOT' for row in members), members
success(api(f"/channel/{c6}/member/{robot['virtualUserId']}",at,method='DELETE'))

# AC-13 lifecycle: promote, remove member, transfer, leave, dissolve
success(api(f'/channel/{c1}/admin',at,{'userId':bid,'isAdmin':True}))
assert summary(bt,c1)['role']=='ADMIN'
success(api(f'/channel/{c1}/member/{did}',bt,method='DELETE'))
assert all(row['id']!=c1 for row in channels_for(dt)), 'Removed member must lose the channel'
assert success(api(f'/channel/{c1}/join',dt,{'reason':''}))=='JOINED'
denied(api(f'/channel/{c1}/transfer',bt,{'newOwnerId':bid}))
success(api(f'/channel/{c1}/transfer',at,{'newOwnerId':bid}))
assert summary(at,c1)['role']=='MEMBER' and summary(bt,c1)['role']=='OWNER'
denied(api(f'/channel/{c1}',at,method='DELETE'))
success(api(f'/channel/{c1}/leave',at,{}))
assert all(row['id']!=c1 for row in channels_for(at)), 'Departed member must lose the channel'
ch5=success(api('/channel',bt,{'name':'解散频道'+suffix,'type':'PUBLIC','needAudit':0}))
c5=ch5['id']
success(api(f'/channel/{c5}/join',at,{'reason':''}))
success(api(f'/channel/{c5}',bt,method='DELETE'))
assert all(row['id']!=c5 for row in channels_for(bt)) and all(row['id']!=c5 for row in channels_for(at)), 'Dissolve must remove channel for everyone'

# Owner cannot leave; member leaves a normal channel
denied(api(f'/channel/{c2}/leave',at,{}))
success(api(f'/channel/{c2}/leave',ct,{}))
assert all(row['id']!=c2 for row in channels_for(ct))

print('Channel integration passed: AC-01 create, AC-02 broadcast permission, AC-03 discussion, AC-04 audit join, AC-05 invite, AC-06 square, AC-07 unread split, AC-08 read counts, AC-09 reactions, AC-10 edit, AC-12 robot, AC-13 lifecycle, AC-14 recall, AC-15 clear history')
