"""Channel moderation integration checks for an isolated backend and disposable database."""
import json
import os
import pathlib
import re
import subprocess
import uuid
from concurrent.futures import ThreadPoolExecutor
from threading import Barrier
from urllib.error import HTTPError
from urllib.parse import urlencode
from urllib.request import Request, urlopen

assert os.getenv('WUJIE_RUN_ISOLATED_CHANNEL_ADMIN_TESTS') == '1', 'Run only against the isolated backend'
BASE = 'http://127.0.0.1:19083/api'
PASSWORD = 'IntegrationOnly!123'
SECRET = pathlib.Path(__file__).resolve().parents[1] / 'src/main/java/com/wujie/im/util/AesUtil.java'
AES_KEY = re.search(r'SECRET_KEY = "([^"]+)"', SECRET.read_text())[1][:32].encode().hex()
PREFIX = uuid.uuid4().hex[:8]


def api(path, actor=None, body=None, method=None, key=None, status=200, reason=None):
    accepted = status if isinstance(status, tuple) else (status,)
    headers = {'Content-Type': 'application/json'}
    if actor:
        headers['Authorization'] = 'Bearer ' + actor['accessToken']
    if key:
        headers['Idempotency-Key'] = key
    request = Request(BASE + path, data=json.dumps(body).encode() if body is not None else None,
                      headers=headers, method=method or ('POST' if body is not None else 'GET'))
    try:
        response = urlopen(request, timeout=20)
    except HTTPError as error:
        response = error
    with response:
        content = response.read()
        response_headers = response.headers
        if response_headers.get_content_type() != 'application/json':
            assert response.status in accepted, (path, response.status)
            return content, response_headers
    result = json.loads(content)
    assert result['code'] in accepted, (path, result.get('code'), result.get('msg'))
    data = result.get('data')
    if isinstance(data, str) and path.startswith(('/message', '/conversation', '/robot')):
        plaintext = subprocess.check_output(
            ['openssl', 'enc', '-d', '-aes-256-cbc', '-K', AES_KEY, '-iv', b'1234567890123456'.hex(), '-a', '-A'],
            input=data.encode())
        data = json.loads(plaintext)
    if reason:
        assert data and data.get('reason') == reason, (path, data)
    return data, response_headers


def new_user(label):
    credentials = {'username': 'ca_' + label + PREFIX, 'password': PASSWORD}
    api('/auth/register', body=credentials)
    return api('/auth/login', body=credentials)[0]


def admin_query(**filters):
    return api('/admin/channels?' + urlencode(filters), admin)[0]


def summary(actor, target):
    return next((row for row in api('/channel/list', actor)[0] if row['id'] == target), None)


def send(actor, conversation, content, stream='DISCUSSION', **extra):
    return api('/message/send', actor, {'conversationId': conversation, 'content': content,
        'contentType': 'TEXT', 'stream': stream, **extra})[0]


def moderation(target, action, version, key=None, status=200, reason=None, explanation=None):
    body = {'action': action, 'expectedVersion': str(version), 'internalReason': '内部依据_' + PREFIX,
            'publicExplanation': explanation or action + '_通知_' + PREFIX}
    if action == 'DISSOLVE':
        body['confirmChannelId'] = str(target)
    return api(f'/admin/channels/{target}/actions', admin, body, key=key or uuid.uuid4().hex,
               status=status, reason=reason)[0]


def notices(actor):
    rows = api('/notification/list/' + str(actor['userId']), actor)[0]
    return [row for row in rows if row['type'] == 'CHANNEL_MODERATION' and PREFIX in row['content']]


def upload(conversation):
    boundary = uuid.uuid4().hex
    chunks = [f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"\r\n\r\n{value}\r\n'
              for name, value in [('conversationId', conversation), ('uploadRequestId', PREFIX), ('image', 'false')]]
    chunks.append(f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="verify.txt"\r\n'
                  f'Content-Type: text/plain\r\n\r\nretained channel attachment\r\n--{boundary}--\r\n')
    request = Request(BASE + '/desktop/attachments', ''.join(chunks).encode(), headers={
        'Authorization': 'Bearer ' + owner['accessToken'], 'Content-Type': 'multipart/form-data; boundary=' + boundary})
    with urlopen(request, timeout=20) as response:
        result = json.load(response)
    assert result['code'] == 200, result.get('msg')
    return result['data']['attachmentId']


admin = api('/auth/login', body={'username': os.getenv('WUJIE_CHANNEL_ADMIN_USER', 'channel_admin_verify'),
    'password': os.getenv('WUJIE_CHANNEL_ADMIN_PASSWORD', PASSWORD)})[0]
owner, moderator, member, outsider = [new_user(label) for label in ('owner', 'mod', 'member', 'outside')]
private = api('/channel', owner, {'name': '验收_%' + PREFIX, 'type': 'PRIVATE', 'description': '私密详情不外露'})[0]
cid = private['id']
invite = private['inviteCode']
for recipient in [moderator, member]:
    api('/channel/join/invite/' + invite, recipient, {})
api(f'/channel/{cid}/admin', owner, {'userId': moderator['userId'], 'isAdmin': True})
owner_conversation = summary(owner, cid)['conversationId']
member_conversation = summary(member, cid)['conversationId']

for actor in (owner, moderator, member, outsider):
    api('/admin/channels', actor, status=403)
    api('/admin/channels/' + str(cid), actor, status=403)
    api(f'/admin/channels/{cid}/actions', actor, {}, status=403)
api('/admin/channels', status=401)
api(f'/channel/{cid}', admin, status=403)
api('/notification/send', outsider, {'type': 'CHANNEL_MODERATION', 'userId': member['userId'],
    'title': 'forbidden', 'content': PREFIX}, status=403)
api('/admin/channels?page=invalid', admin, status=400, reason='INVALID_CHANNEL_ACTION')

private_fields = {'id', 'name', 'type', 'ownerId', 'memberCount', 'status'}
data, headers = api(f'/admin/channels/{cid}', admin)
assert set(data) == private_fields and data['memberCount'] == 3 and data['ownerId'] == str(owner['userId'])
assert headers.get('X-Channel-Moderation-Version') == '0' and headers.get('Cache-Control') == 'no-store'
page = admin_query(keyword='_%' + PREFIX, type='PRIVATE', size=1)
assert page['total'] == 1 and set(page['items'][0]) == private_fields
api('/admin/channels?type=PRIVATE&needAudit=1', admin, status=400)
assert not api('/channel/square?' + urlencode({'keyword': PREFIX}), outsider)[0]

public = api('/channel', owner, {'name': '公开_' + PREFIX, 'type': 'PUBLIC', 'needAudit': 1})[0]
pid = public['id']
assert [admin_query(keyword=PREFIX, size=1, page=page)['items'][0]['id'] for page in (1, 2)] == [str(pid), str(cid)]
api(f'/channel/{pid}/join', outsider, {'reason': '验收申请'})
approval = api(f'/channel/{pid}/joinRequests', owner)[0][0]['id']
assert admin_query(id=pid, type='PUBLIC', needAudit=1)['total'] == 1

history = send(owner, owner_conversation, '历史保留_' + PREFIX)
robot = api('/robot/create', owner, {'name': '频道验收机器人_' + PREFIX, 'type': 'AI'})[0]
api(f'/channel/{cid}/robot', owner, {'robotId': robot['id']})
attachment = upload(owner_conversation)
attachment_message = send(owner, owner_conversation, '附件_' + PREFIX, 'BROADCAST', attachmentIds=[attachment])
asset_url = f'/desktop/attachments/{member_conversation}/{attachment_message["id"]}/{attachment}'
assert api(asset_url, member)[0] == b'retained channel attachment'

if os.getenv('WUJIE_CHANNEL_ADMIN_VERIFY_ROLLBACK') == '1':
    moderation(cid, 'SUSPEND', 0, status=500, explanation='channel-admin-verify-fail-notification')
    assert summary(member, cid)['status'] == 'ACTIVE'
    assert api(f'/admin/channels/{cid}', admin)[1].get('X-Channel-Moderation-Version') == '0'
    assert api('/admin/channel-actions?' + urlencode({'channelId': cid}), admin)[0]['total'] == 0
    for actor in (owner, moderator, member):
        notifications = api('/notification/list/' + str(actor['userId']), actor)[0]
        assert all(row['content'] != 'channel-admin-verify-fail-notification' for row in notifications)
    print('Channel admin rollback verified: failed notification preserves channel state and creates no audit or notices')

same_key = uuid.uuid4().hex
with ThreadPoolExecutor(max_workers=2) as pool:
    pauses = list(pool.map(lambda _: moderation(cid, 'SUSPEND', 0, same_key), range(2)))
assert pauses[0] == pauses[1] and pauses[0]['version'] == '1'
moderation(cid, 'SUSPEND', 0, same_key, status=409, reason='CHANNEL_IDEMPOTENCY_CONFLICT', explanation='other')
moderation(cid, 'RESTORE', 0, status=409, reason='CHANNEL_STATE_CONFLICT')
assert summary(member, cid)['status'] == 'SUSPENDED'
assert api('/channel/invite/' + invite, outsider, status=403, reason='CHANNEL_SUSPENDED')[0] == {'reason': 'CHANNEL_SUSPENDED'}
api('/channel/join/invite/' + invite, outsider, {}, status=403, reason='CHANNEL_SUSPENDED')
api(f'/channel/{cid}/robot', owner, {'robotId': robot['id']}, status=403, reason='CHANNEL_SUSPENDED')
api('/desktop/forward', owner, {'sourceConversationId': owner_conversation, 'targetConversationId': owner_conversation,
    'messageIds': [history['id']], 'mode': 'INDIVIDUAL', 'requestId': uuid.uuid4().hex}, status=403, reason='CHANNEL_SUSPENDED')
for actor, conversation, stream in [(owner, owner_conversation, 'BROADCAST'), (member, member_conversation, 'DISCUSSION')]:
    api('/message/send', actor, {'conversationId': conversation, 'stream': stream, 'content': 'blocked'},
        status=403, reason='CHANNEL_SUSPENDED')
assert any(row['id'] == history['id'] for row in api(f'/conversation/{member_conversation}/messages?stream=DISCUSSION', member)[0])
assert api(asset_url, member)[0] == b'retained channel attachment'
assert [len(notices(actor)) for actor in (owner, moderator, member, outsider)] == [1, 1, 1, 0]

moderation(pid, 'SUSPEND', 0)
assert not api('/channel/square?' + urlencode({'keyword': PREFIX}), outsider)[0]
api(f'/channel/joinRequest/{approval}/handle?action=AGREE', owner, method='POST', status=403, reason='CHANNEL_SUSPENDED')
assert api(f'/channel/{pid}/joinRequests', owner)[0][0]['id'] == approval
moderation(pid, 'DISSOLVE', 1)
assert admin_query(id=pid, status='DISSOLVED')['total'] == 1

moderation(cid, 'RESTORE', 1)
assert api('/channel/invite/' + invite, outsider)[0]['id'] == cid
assert summary(member, cid)['status'] == 'ACTIVE'
assert moderation(cid, 'SUSPEND', 0, same_key) == pauses[0]
send(member, member_conversation, '恢复后发言_' + PREFIX)
moderation(cid, 'DISSOLVE', 2)
assert all(summary(actor, cid) is None for actor in (owner, moderator, member))
for path in (f'/conversation/{member_conversation}/messages?stream=DISCUSSION', asset_url,
             f'/stickers/messages/{member_conversation}/{history["id"]}/asset'):
    api(path, member, status=403, reason='CHANNEL_UNAVAILABLE')
api(f'/conversation/{member_conversation}/visibility?visibility=OPEN', member, method='PUT',
    status=403, reason='CHANNEL_UNAVAILABLE')
assert api('/message/search-all?' + urlencode({'keyword': PREFIX}), member)[0] == []
api('/channel/invite/' + invite, outsider, status=404, reason='CHANNEL_INVITE_UNAVAILABLE')
api('/channel/join/invite/' + invite, outsider, {}, status=404, reason='CHANNEL_INVITE_UNAVAILABLE')
moderation(cid, 'RESTORE', 3, status=409, reason='CHANNEL_STATE_CONFLICT')
assert [len(notices(actor)) for actor in (owner, moderator, member, outsider)] == [5, 3, 3, 0]
assert all('内部依据' not in row['content'] and row.get('sourceId') is None for row in notices(member))
api('/notification/read/' + str(notices(member)[0]['id']), member, method='PUT')
assert int(notices(member)[0]['isRead']) == 1

audit = api('/admin/channel-actions?' + urlencode({'channelId': cid}), admin)[0]
assert audit['total'] == 3 and {row['action'] for row in audit['items']} == {'SUSPEND', 'RESTORE', 'DISSOLVE'}
assert all(row['internalReason'] == '内部依据_' + PREFIX and row['occurredAt'].endswith('Z') for row in audit['items'])

race = api('/channel', owner, {'name': '并发_' + PREFIX, 'type': 'PUBLIC'})[0]
race_id = race['id']
race_conv = summary(owner, race_id)['conversationId']
start = Barrier(4)


def compete(operation):
    start.wait(timeout=10)
    return operation()


jobs = [
    lambda: api(f'/channel/{race_id}', owner, method='DELETE', status=(200, 403)),
    lambda: moderation(race_id, 'DISSOLVE', 0, status=(200, 409)),
    lambda: api(f'/channel/{race_id}/join', outsider, {}, status=(200, 403)),
    lambda: api('/message/send', owner, {'conversationId': race_conv, 'content': '并发消息', 'stream': 'BROADCAST'}, status=(200, 403)),
]
with ThreadPoolExecutor(max_workers=4) as pool:
    list(pool.map(compete, jobs))
race_audit = api('/admin/channel-actions?' + urlencode({'channelId': race_id}), admin)[0]
assert race_audit['total'] == 1 and race_audit['items'][0]['toStatus'] == 'DISSOLVED'
assert all(summary(actor, race_id) is None for actor in (owner, outsider))
api(f'/conversation/{race_conv}/visibility?visibility=OPEN', owner, method='PUT', status=403)
print('Channel admin verification passed: isolated projections, permission, concurrent replay, lifecycle, notification and revoked history/assets')
