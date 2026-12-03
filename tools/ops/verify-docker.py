"""仅对 127.0.0.1:18080 的隔离环境进行合成数据验收。"""
import argparse
import http.cookiejar
import json
from pathlib import Path
import urllib.error
import urllib.request
from datetime import datetime
from zoneinfo import ZoneInfo

ROOT = Path(__file__).resolve().parents[2]
STATE = ROOT / '.local/docker-verify-state.json'
BASE = 'http://127.0.0.1:18080'


class Client:
    def __init__(self):
        self.opener = urllib.request.build_opener(
            urllib.request.ProxyHandler({}),
            urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
        self.token = None

    def request(self, path, data=None, method=None, status=200):
        # 模拟浏览器携带的外部来源，覆盖代理丢失端口导致的 CORS 拒绝。
        headers = {'Content-Type': 'application/json', 'Origin': BASE}
        if self.token:
            headers['X-XSRF-TOKEN'] = self.token
        req = urllib.request.Request(BASE + path,
            data=json.dumps(data).encode() if data is not None else None,
            headers=headers, method=method or ('POST' if data is not None else 'GET'))
        try:
            response = self.opener.open(req, timeout=20)
        except urllib.error.HTTPError as err:
            response = err
        body = response.read().decode()
        assert response.status == status, (path, response.status, body)
        result = json.loads(body)
        return result.get('data') if status == 200 else result

    def login(self, user, password):
        self.token = self.request('/api/v1/auth/csrf')['token']
        me = self.request('/api/v1/auth/login', {'username': user, 'password': password})
        assert self.request('/api/v1/auth/me')['username'] == user
        return me


def check(s, c, a, state):
    rid, tid = state['residentId'], state['taskId']
    assert s.request(f'/api/v1/residents/{rid}')['name'] == state['name']
    assert c.request(f'/api/v1/residents/{rid}')['id'] == rid
    a.request(f'/api/v1/residents/{rid}', status=403)
    assert c.request(f'/api/v1/care-tasks/{tid}')['task']['status'] == 'COMPLETED'
    s.request('/api/v1/dashboard/overview')
    s.request('/api/v1/dashboard/charts')
    print('PASS: 三角色登录、数据权限、已保存档案、已完成任务、首页接口')


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('mode', choices=['seed', 'check'])
    args = parser.parse_args()
    s, c, a = Client(), Client(), Client()
    s.login('supervisor', 'Super@123456')
    caregiver = c.login('caregiver', 'Care@123456')
    a.login('admin', 'Admin@123456')
    Client().request('/api/v1/auth/me', status=401)
    Client().request('/api/v1/auth/login', {'username': 'supervisor', 'password': 'invalid'}, status=403)
    if args.mode == 'check':
        check(s, c, a, json.loads(STATE.read_text()))
        return
    now = datetime.now(ZoneInfo('Asia/Shanghai'))
    today, suffix = now.date().isoformat(), now.strftime('%H%M%S%f')
    name = 'Docker合成验证-' + suffix
    rid = s.request('/api/v1/residents', {'name': name, 'gender': 'OTHER'})['id']
    c.request(f'/api/v1/residents/{rid}', status=404)
    s.request(f'/api/v1/residents/{rid}/assignments', {'caregiverId': caregiver['id'], 'startDate': today})
    bid = s.request('/api/v1/buildings', {'name': '合成验证楼', 'code': suffix})['id']
    fid = s.request('/api/v1/floors', {'buildingId': bid, 'name': '验证层', 'floorNo': 1})['id']
    room = s.request('/api/v1/rooms', {'floorId': fid, 'name': '验证房', 'roomNo': suffix, 'roomType': 'DOUBLE'})['id']
    bed = s.request('/api/v1/beds', {'roomId': room, 'bedNo': 'A'})['id']
    bed2 = s.request('/api/v1/beds', {'roomId': room, 'bedNo': 'B'})['id']
    admission = s.request('/api/v1/admissions', {'residentId': rid, 'bedId': bed, 'note': '合成部署验收'})['id']
    s.request(f'/api/v1/admissions/{admission}/transfer', {'bedId': bed2, 'reason': '合成转床验收'})
    item = s.request('/api/v1/care-items', {'code': suffix, 'name': '合成护理项目'})['id']
    plan = s.request('/api/v1/care-plans', {'residentId': rid, 'startDate': today, 'endDate': today,
        'items': [{'careItemId': item, 'frequency': '每天', 'timeSlots': '09:00,15:00', 'assigneeId': caregiver['id']}]})['id']
    s.request(f'/api/v1/care-plans/{plan}/publish', method='POST')
    batch = {'planId': plan, 'fromDate': today, 'toDate': today}
    first = s.request('/api/v1/care-tasks/batches', batch)
    assert first['totalCreated'] == 2, first
    second = s.request('/api/v1/care-tasks/batches', batch)
    assert second['totalCreated'] == 0 and second['totalExisting'] == 2, second
    tasks = c.request(f'/api/v1/care-tasks?residentId={rid}')
    tid = tasks['items'][0]['id']
    c.request(f'/api/v1/care-tasks/{tid}/start', method='POST')
    c.request(f'/api/v1/care-tasks/{tid}/complete', {'result': 'NORMAL', 'note': '合成部署验收完成'})
    s.request(f'/api/v1/admissions/{admission}/discharge', {'note': '合成退住验收'})
    state = {'residentId': rid, 'taskId': tid, 'name': name}
    STATE.write_text(json.dumps(state, ensure_ascii=False))
    check(s, c, a, state)
    print('PASS: 档案创建与分配、入住转床退住、计划发布、任务生成与防重、护理员执行')


if __name__ == '__main__':
    main()
