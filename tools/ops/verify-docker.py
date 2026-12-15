"""仅对 127.0.0.1:18080 的隔离环境进行合成数据验收。"""
import argparse
import http.cookiejar
import json
import os
from pathlib import Path
import urllib.error
import urllib.request
from datetime import datetime
from zoneinfo import ZoneInfo

ROOT = Path(__file__).resolve().parents[2]
STATE = Path(os.environ.get('ZYHH_VERIFY_STATE', ROOT / '.local/docker-verify-state.json'))
BASE = os.environ.get('ZYHH_VERIFY_BASE', 'http://127.0.0.1:18080').rstrip('/')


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
    assert 'care-task:execute' not in s.request('/api/v1/auth/me')['permissions']
    assert 'care-task:execute' in c.request('/api/v1/auth/me')['permissions']
    assert s.request(f'/api/v1/residents/{rid}')['name'] == state['name']
    assert c.request(f'/api/v1/residents/{rid}')['id'] == rid
    s.request('/api/v1/care-plans', {'residentId': rid, 'startDate': datetime.now(ZoneInfo('Asia/Shanghai')).date().isoformat(),
        'items': [{'careItemId': state['careItemId'], 'frequency': '每天', 'timeSlots': '09:00',
                   'assigneeId': 1}]}, status=422)
    a.request(f'/api/v1/residents/{rid}', status=403)
    detail = c.request(f'/api/v1/care-tasks/{tid}')
    assert detail['task']['status'] == 'COMPLETED'
    assert any(row['action'] == 'COMPLETE' for row in detail['records'])
    assert c.request(f"/api/v1/care-tasks/{state['cancelledTaskId']}")['task']['status'] == 'CANCELLED'
    assert s.request(f"/api/v1/care-plans/{state['planId']}")['status'] == 'ARCHIVED'
    discharge_audit = s.request(f"/api/v1/audit-events?objectType=ADMISSION&objectId={state['admissionId']}&residentId={rid}")
    assert any(row['action'] == 'ADMISSION_DISCHARGE' for row in discharge_audit['items'])
    s.request(f'/api/v1/care-tasks/{tid}/start', method='POST', status=403)

    supervisor = s.request('/api/v1/dashboard/overview')
    assert supervisor['scope'] == 'ALL' and supervisor['overdueTasks'] >= 0
    assert len(s.request('/api/v1/dashboard/charts?days=14')['taskTrend']) == 14
    s.request('/api/v1/dashboard/system', status=403)
    caregiver_charts = c.request('/api/v1/dashboard/charts?days=14')
    assert len(caregiver_charts['taskTrend']) == 14 and caregiver_charts['bedUsage'] == []
    c.request('/api/v1/dashboard/system', status=403)
    a.request('/api/v1/dashboard/overview', status=403)
    system = a.request('/api/v1/dashboard/system')
    assert {'activeUsers', 'enabledBeds', 'buildings', 'publishedDocuments', 'dataAsOf'} <= system.keys()
    assert 'occupiedBeds' not in system and 'totalResidents' not in system

    query = f'/api/v1/audit-events?objectType=CARE_TASK&objectId={tid}&residentId={rid}'
    supervisor_events = s.request(query)
    caregiver_events = c.request(query)
    admin_events = a.request(query)
    assert {row['action'] for row in supervisor_events['items']} >= {'CARE_TASK_START', 'CARE_TASK_COMPLETE'}
    assert {row['action'] for row in caregiver_events['items']} >= {'CARE_TASK_START', 'CARE_TASK_COMPLETE'}
    caregiver_discharge = c.request(f"/api/v1/audit-events?objectType=ADMISSION&objectId={state['admissionId']}&residentId={rid}")
    assert caregiver_discharge['total'] == 0
    assert admin_events['total'] == 0
    assert '合成部署验收完成' not in json.dumps(supervisor_events, ensure_ascii=False)

    overdue = c.request(f'/api/v1/care-tasks?overdue=true&residentId={rid}')
    assert all(item['status'] in {'PENDING', 'IN_PROGRESS'} for item in overdue['items'])
    assert all(item['id'] != tid for item in overdue['items'])
    print('PASS: 三角色会话与数据范围、主管不可执行、管理员统计隔离、逾期过滤、任务/退住审计和分页趋势')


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
    open_task = next(task for task in tasks['items'] if task['id'] != tid)
    c.request(f'/api/v1/care-tasks/{tid}/start', method='POST')
    c.request(f'/api/v1/care-tasks/{tid}/complete', {'result': 'NORMAL', 'note': '合成部署验收完成'})
    blocked_plan = s.request(f'/api/v1/admissions/{admission}/discharge',
                             {'note': '合成退住验收'}, status=422)
    assert '归档' in blocked_plan['error']['message'], blocked_plan
    s.request(f'/api/v1/care-plans/{plan}/archive', method='POST')
    blocked_task = s.request(f'/api/v1/admissions/{admission}/discharge',
                             {'note': '合成退住验收'}, status=422)
    assert '未完成' in blocked_task['error']['message'], blocked_task
    s.request(f"/api/v1/care-tasks/{open_task['id']}/cancel", {'reason': '退住前显式清理合成任务'})
    s.request(f'/api/v1/admissions/{admission}/discharge', {'note': '合成退住验收'})
    blocked_plan = {'residentId': rid, 'startDate': today, 'endDate': today,
                    'items': [{'careItemId': item, 'frequency': '每天', 'timeSlots': '09:00',
                               'assigneeId': caregiver['id']}]}
    s.request('/api/v1/care-plans', blocked_plan, status=422)
    state = {'residentId': rid, 'taskId': tid, 'cancelledTaskId': open_task['id'], 'planId': plan, 'admissionId': admission,
             'careItemId': item, 'name': name}
    STATE.write_text(json.dumps(state, ensure_ascii=False))
    check(s, c, a, state)
    print('PASS: 档案创建与分配、入住转床、任务生成与防重、计划/任务显式收尾、退住后禁止新护理计划')


if __name__ == '__main__':
    main()
