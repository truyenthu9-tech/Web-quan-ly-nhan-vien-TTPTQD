import { randomBytes, randomUUID } from 'node:crypto';
import { setTimeout as delay } from 'node:timers/promises';
import { spreadsheet } from './office.mjs';

const origin = (process.env.PTQD_BASE_URL || 'http://127.0.0.1:8080') + '/api/v1';
const director = {
  username: process.env.BOOTSTRAP_DIRECTOR_USERNAME,
  password: process.env.BOOTSTRAP_DIRECTOR_PASSWORD,
};
if (!director.username || !director.password) {
  throw new Error('Set BOOTSTRAP_DIRECTOR_USERNAME and BOOTSTRAP_DIRECTOR_PASSWORD before seeding.');
}
const password = () => randomBytes(24).toString('base64url') + 'A!';
const plans = [
  { username: 'nhanvien.mau1', fullName: 'Nguyễn An (mẫu)', project: 'Dự án mẫu An Phú', code: 'MAU-AN-PHU-01', count: 3, late: 1 },
  { username: 'nhanvien.mau2', fullName: 'Trần Bình (mẫu)', project: 'Dự án mẫu Bình Minh', code: 'MAU-BINH-MINH-02', count: 3, late: 1 },
  { username: 'nhanvien.mau3', fullName: 'Lê Chi (mẫu)', project: 'Dự án mẫu Hòa Lạc', code: 'MAU-HOA-LAC-03', count: 12, late: 5 },
];

async function request(path, { method = 'GET', token, body, key } = {}) {
  const headers = new Headers();
  if (token) headers.set('Authorization', `Bearer ${token}`);
  if (key) headers.set('Idempotency-Key', key);
  if (body && !(body instanceof FormData)) headers.set('Content-Type', 'application/json');
  const response = await fetch(origin + path, {
    method,
    headers,
    body: body instanceof FormData ? body : body ? JSON.stringify(body) : undefined,
    signal: AbortSignal.timeout(30000),
  });
  const value = await response.json().catch(() => null);
  if (!response.ok) throw new Error(`${method} ${path}: HTTP ${response.status} ${JSON.stringify(value)}`);
  return value;
}

const directorSession = await request('/auth/login', { method: 'POST', body: director });
const now = Date.now();
const day = 86400000;
const scheduleSteps = Array.from({ length: 12 }, (_, index) => {
  const start = index === 0 ? now - 10 * day : now + (index - 2) * 7 * day;
  const end = index === 0 ? now - day : now + (index - 1) * 7 * day;
  return { stepNo: index + 1, startsAt: new Date(start).toISOString(), endsAt: new Date(end).toISOString() };
});

for (const [projectIndex, plan] of plans.entries()) {
  plan.password = password();
  await request('/accounts', {
    method: 'POST', token: directorSession.accessToken,
    body: { username: plan.username, fullName: plan.fullName, role: 'EMPLOYEE', initialPassword: plan.password },
  });
  const employee = await request('/auth/login', {
    method: 'POST', body: { username: plan.username, password: plan.password },
  });
  const project = await request('/projects', {
    method: 'POST', token: employee.accessToken, key: randomUUID(),
    body: { identityKey: plan.code, name: plan.project, documentRef: 'Hồ sơ minh họa', assignedTarget: plan.count },
  });
  plan.projectId = project.projectId;
  const draft = await request(`/projects/${plan.projectId}/schedule-draft`, {
    method: 'PUT', token: employee.accessToken, body: { steps: scheduleSteps },
  });
  const submitted = await request(`/schedules/${draft.scheduleId}/submit`, {
    method: 'POST', token: employee.accessToken, body: { version: draft.version },
  });
  const approved = await request(`/schedules/${draft.scheduleId}/approve`, {
    method: 'POST', token: directorSession.accessToken, body: { version: submitted.version },
  });

  const rows = [['identityKey', 'fullName', 'address', 'locality', 'mapSheet', 'parcelNo', 'areaM2']];
  for (let index = 0; index < plan.count; index++) {
    const number = String(index + 1).padStart(2, '0');
    rows.push([
      `MAU-${projectIndex + 1}-${number}`,
      `Hộ dân mẫu ${projectIndex + 1}-${number}`,
      'Địa chỉ giả lập', 'Khu vực mẫu', '01', number, String(80 + index * 7),
    ]);
  }
  {
    const file = new FormData();
    file.set('file', new Blob([spreadsheet(rows)]), `ho-dan-mau-${projectIndex + 1}.xlsx`);
    const uploaded = await request(`/projects/${plan.projectId}/imports`, {
      method: 'POST', token: employee.accessToken, body: file, key: randomUUID(),
    });
    let batch;
    for (let attempt = 0; attempt < 60; attempt++) {
      batch = await request(`/imports/${uploaded.batchId}`, { token: employee.accessToken });
      if (batch.status === 'REVIEW') break;
      if (batch.status === 'FAILED') throw new Error(`Import failed for ${plan.project}: ${JSON.stringify(batch)}`);
      await delay(500);
    }
    if (batch.status !== 'REVIEW') throw new Error(`Import timed out for ${plan.project}`);
    const rowsResponse = await request(`/imports/${uploaded.batchId}/rows`, { token: employee.accessToken });
    const validation = await request(`/imports/${uploaded.batchId}/validate`, {
      method: 'POST', token: employee.accessToken, body: { revision: batch.revision },
    });
    if (validation.issues.length) throw new Error(`Import validation failed: ${JSON.stringify(validation.issues)}`);
    await request(`/imports/${uploaded.batchId}/confirm`, {
      method: 'POST', token: employee.accessToken, key: randomUUID(),
      body: { revision: batch.revision, confirmedRowIds: rowsResponse.items.map(row => row.rowId) },
    });
  }
  let citizens;
  for (let attempt = 0; attempt < 60; attempt++) {
    citizens = await request(`/projects/${plan.projectId}/steps/1/citizens?size=50`, {
      token: employee.accessToken,
    });
    if (citizens.items.length === plan.count) break;
    await delay(500);
  }
  if (citizens.items.length !== plan.count) throw new Error(`Expected ${plan.count} people in ${plan.project}, got ${citizens.items.length}`);
  for (const [index, citizen] of citizens.items.entries()) {
    if (index < plan.late) continue;
    await request(`/projects/${plan.projectId}/steps/1/citizens/${citizen.projectCitizenId}/result`, {
      method: 'PUT', token: employee.accessToken,
      body: { status: 'GREEN', note: 'Hoàn thành đúng tiến độ (dữ liệu mẫu)', version: citizen.resultVersion },
    });
  }
  const steps = await request(`/projects/${plan.projectId}/steps`, { token: employee.accessToken });
  console.log(JSON.stringify({
    project: plan.project,
    people: citizens.items.length,
    late: plan.late,
    onTime: plan.count - plan.late,
    schedule: approved.status,
    firstStep: steps.steps[0],
  }));
}
console.log('Employee credentials for this local seed:');
for (const plan of plans) console.log(`${plan.username} ${plan.password}`);

