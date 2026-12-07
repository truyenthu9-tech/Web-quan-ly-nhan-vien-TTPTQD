import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { randomUUID } from 'node:crypto';

// Run only against the disposable PC stack created for this integration check.
const config = JSON.parse((await readFile('work/zalo-test/config.json', 'utf8')).replace(/^\uFEFF/, ''));
const ports = { auth: 18081, project: 18082, drs: 18083 };
async function request(service, path, token, body, method = body ? 'POST' : 'GET') {
  const response = await fetch(`http://127.0.0.1:${ports[service]}${path}`, {
    method, headers: { 'Content-Type': 'application/json', 'Idempotency-Key': randomUUID(),
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...(path.startsWith('/internal/') ? { 'X-Service-Name': 'drs', 'X-Service-Key': config.key } : {}) },
    body: body ? JSON.stringify(body) : undefined, signal: AbortSignal.timeout(15000),
  });
  const result = await response.json();
  assert.ok(response.ok, `${service} ${path} ${response.status}`);
  return result;
}
const director = await request('auth', '/api/v1/auth/login', null,
  { username: 'zalo-isolated-director', password: config.password });
const username = `zalo-fake-${randomUUID().slice(0, 8)}`;
await request('auth', '/api/v1/accounts', director.accessToken,
  { username, fullName: 'Nhân viên giả lập Zalo', role: 'EMPLOYEE', initialPassword: config.password });
const employee = await request('auth', '/api/v1/auth/login', null, { username, password: config.password });
const project = await request('project', '/api/v1/projects', employee.accessToken, { name: 'Dự án Zalo cô lập' });
const path = `/api/v1/projects/${project.projectId}`;
await request('project', `${path}/citizens`, employee.accessToken, { fullName: 'Hộ giả lập' });
const steps = Array.from({ length: 12 }, (_, index) => ({ stepNo: index + 1,
  startsAt: new Date(Date.now() - 172800000).toISOString(), endsAt: new Date(Date.now() - 3600000).toISOString() }));
const draft = await request('project', `${path}/schedule-draft`, employee.accessToken, { steps }, 'PUT');
const submitted = await request('project', `/api/v1/schedules/${draft.scheduleId}/submit`, employee.accessToken, { version: draft.version });
await request('project', `/api/v1/schedules/${draft.scheduleId}/approve`, director.accessToken, { version: submitted.version });
const names = await request('auth', `/internal/v1/accounts/employee-names?id=${employee.accountId}`);
assert.equal(names[0].fullName, 'Nhân viên giả lập Zalo');
const overdue = await request('project', `/internal/v1/progress/overdue?asOf=${new Date().toISOString()}`);
assert.equal(overdue.items.filter(item => item.projectId === project.projectId).length, 12);
assert.ok(overdue.items.every(item => item.deadline && item.green === 0 && item.total === 1));
// The scan snapshots are minute aligned. Wait through the next minute boundary.
let notices;
const projectAlerts = page => page.items.filter(item => item.type === 'OVERDUE' && item.payload.projectId === project.projectId);
for (let attempt = 0; attempt < 90; attempt++) {
  notices = await request('drs', '/api/v1/notifications?size=100&unread=true', director.accessToken);
  if (projectAlerts(notices).length === 12) break;
  await new Promise(resolve => setTimeout(resolve, 1000));
}
assert.equal(projectAlerts(notices).length, 12);
await new Promise(resolve => setTimeout(resolve, 3500));
assert.equal(projectAlerts(await request('drs', '/api/v1/notifications?size=100', director.accessToken)).length, 12);
const foreign = await fetch(`http://127.0.0.1:18083/api/v1/notifications/${notices.items[0].id}/read`, {
  method: 'PATCH', headers: { Authorization: `Bearer ${employee.accessToken}`, 'Content-Type': 'application/json' },
  body: JSON.stringify({ read: true }),
});
assert.equal(foreign.status, 404);
console.log('PASS overdue detection, deadline, employee name API, durable scheduler notifications, dedup and recipient isolation');
