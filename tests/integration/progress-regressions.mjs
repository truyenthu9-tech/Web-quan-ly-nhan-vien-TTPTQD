import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { readFile } from 'node:fs/promises';

const origin = process.env.PTQD_TEST_ORIGIN || 'http://127.0.0.1:8080';
const projectOrigin = process.env.PTQD_TEST_PROJECT_ORIGIN || 'http://127.0.0.1:8082';
const settings = process.env.PTQD_TEST_SETTINGS || new URL('../../work/local/settings.json', import.meta.url);
const config = JSON.parse((await readFile(settings, 'utf8')).replace(/^\uFEFF/, ''));
const tag = randomUUID().slice(0, 8);
const password = randomUUID() + 'Aa!1';

async function request(path, { token, method = 'GET', body, key, expected = 200 } = {}) {
  const headers = {};
  if (token) headers.Authorization = `Bearer ${token}`;
  if (body) headers['Content-Type'] = 'application/json';
  if (key) headers['Idempotency-Key'] = key;
  const response = await fetch(origin + '/api/v1' + path, {
    method, headers, body: JSON.stringify(body), signal: AbortSignal.timeout(15000),
  });
  const data = await response.json();
  assert.equal(response.status, expected, `${method} ${path}: ${data.code ?? ''}`);
  return data;
}

const login = (username, pass) => request('/auth/login', { method: 'POST', body: { username, password: pass } });
const director = (await login(config.BOOTSTRAP_DIRECTOR_USERNAME, config.BOOTSTRAP_DIRECTOR_PASSWORD)).accessToken;

async function employee(label) {
  const username = `progress-${tag}-${label}`;
  await request('/accounts', { token: director, method: 'POST', expected: 201,
    body: { username, fullName: `Nhân viên giả ${tag} ${label}`, role: 'EMPLOYEE', initialPassword: password } });
  return login(username, password);
}

async function project(owner, label) {
  return request('/projects', { token: owner.accessToken, method: 'POST', key: randomUUID(), expected: 201,
    body: { name: `Tiến độ giả ${tag} ${label}` } });
}

async function citizens(path, owner, count, label) {
  const ids = [];
  for (let index = 1; index <= count; index++) {
    const { projectCitizenId } = await request(`${path}/citizens`, { token: owner.accessToken, method: 'POST',
      key: randomUUID(), body: { fullName: `Hộ giả ${tag} ${label} ${index}` } });
    ids.push(projectCitizenId);
  }
  return ids;
}

async function approveSchedule(path, owner, overdue = false) {
  const start = new Date(Date.now() - 172800000).toISOString();
  const end = new Date(Date.now() + (overdue ? -3600000 : 86400000)).toISOString();
  const steps = Array.from({ length: 12 }, (_, index) => ({ stepNo: index + 1, startsAt: start, endsAt: end }));
  const draft = await request(`${path}/schedule-draft`, { token: owner.accessToken, method: 'PUT', body: { steps } });
  const schedule = `/schedules/${draft.scheduleId}`;
  const submitted = await request(schedule + '/submit', { token: owner.accessToken, method: 'POST', body: { version: draft.version } });
  await request(schedule + '/approve', { token: director, method: 'POST', body: { version: submitted.version } });
}

const save = (path, stepNo, id, token, status, version = 0, note = '', expected = 200) =>
  request(`${path}/steps/${stepNo}/citizens/${id}/result`, { token, method: 'PUT', body: { status, version, note }, expected });

async function statistics(projectId) {
  const data = await request(`/statistics/projects?projectId=${projectId}`, { token: director });
  assert.deepEqual(data.items.map(item => item.projectId), [projectId]);
  return data.items[0];
}

async function internal(path) {
  const response = await fetch(`${projectOrigin}/internal/v1/progress/${path}`, {
    headers: { 'X-Service-Name': 'drs', 'X-Service-Key': config.DRS_SERVICE_KEY }, signal: AbortSignal.timeout(15000),
  });
  assert.equal(response.status, 200);
  return response.json();
}

const scenarios = {
  async A1() {
    const a = await employee('a1-a');
    const b = await employee('a1-b');
    const main = await project(a, 'A1');
    const path = `/projects/${main.projectId}`;
    const mine = await citizens(path, a, 3, 'A1-A');
    const empty = await project(b, 'A1 empty');
    for (const [id, count] of [[main.projectId, 3], [empty.projectId, 0]]) {
      const result = await statistics(id);
      assert.deepEqual([result.population, result.counts.population], [count, count]);
      if (count === 0) assert.equal(result.progress, null);
    }
    const join = await request(`${path}/memberships/self`, { token: b.accessToken, method: 'POST', expected: 201,
      body: { confirmationRef: main.identityKey } });
    await citizens(path, b, 5, 'A1-B');
    const before = await statistics(main.projectId);
    assert.deepEqual([before.population, before.counts.population], [8, 8], 'A1 population with 3 + 5');
    await request(`${path}/citizens/${mine[0]}/transfer`, { token: director, method: 'POST',
      body: { fromMembershipId: main.membershipId, toMembershipId: join.membershipId } });
    const after = await statistics(main.projectId);
    assert.deepEqual([after.population, after.counts.population], [8, 8], 'A1 population after transfer');
    await request(`/statistics/projects?projectId=${main.projectId}`, { token: a.accessToken, expected: 403 });
  },

  async A2() {
    const owner = await employee('a2');
    const { projectId } = await project(owner, 'A2');
    const path = `/projects/${projectId}`;
    const [id] = await citizens(path, owner, 1, 'A2');
    await approveSchedule(path, owner);
    const note = 'Lý do từ chối ở bước 4';
    const result = await save(path, 4, id, owner.accessToken, 'RED', 0, note);
    const list = (step, token, query = '') => request(`${path}/steps/${step}/citizens?${query}`, { token });
    const scope = `employeeId=${owner.accountId}`;
    for (const query of [scope, scope + '&status=RED']) {
      const { items } = await list(4, director, query);
      assert.equal(items.length, 1, 'A2 director can see current RED');
      assert.deepEqual([items[0].projectCitizenId, items[0].status, items[0].note], [id, 'RED', note]);
    }
    assert.equal((await list(4, director, scope + '&status=GREEN')).total, 0);
    assert.equal((await list(5, director, scope)).total, 0);
    const employeeCurrent = (await list(4, owner.accessToken)).items[0];
    assert.deepEqual([employeeCurrent.status, employeeCurrent.note, employeeCurrent.rejectedStep], ['RED', note, null]);
    const employeeNext = (await list(5, owner.accessToken)).items[0];
    assert.deepEqual([employeeNext.status, employeeNext.note, employeeNext.rejectedStep], ['RED', note, 4]);
    await save(path, 4, id, director, 'GREEN', result.version, '', 403);
    await save(path, 4, id, owner.accessToken, 'GREEN', 0, '', 409);
    await save(path, 5, id, owner.accessToken, 'GREEN', 0, '', 409);
  },

  async A3() {
    const owner = await employee('a3');
    const { projectId } = await project(owner, 'A3');
    const path = `/projects/${projectId}`;
    const ids = await citizens(path, owner, 10, 'A3');
    await approveSchedule(path, owner, true);
    const note = 'Hộ từ chối trong dữ liệu kiểm thử';
    for (const id of ids.slice(0, 6)) {
      await save(path, 4, id, owner.accessToken, 'GREEN');
      await save(path, 5, id, owner.accessToken, 'GREEN');
    }
    for (const id of ids.slice(6, 8)) await save(path, 4, id, owner.accessToken, 'RED', 0, note);

    const date = () => new Date().toISOString();
    const snapshot = async cutoff => {
      const query = new URLSearchParams({ cutoff, periodEnd: cutoff,
        periodStart: new Date(Date.parse(cutoff) - 86400000).toISOString() });
      return (await internal(`weekly-snapshot?${query}`)).projects.find(row => row.projectId === projectId);
    };
    const live = () => request(path + '/steps', { token: owner.accessToken });
    const checkSteps = (steps, expected) => {
      for (const { green, total, percent } of steps.slice(3, 5)) assert.deepEqual([green, total, percent], expected);
    };
    const cutoff = date();
    checkSteps((await live()).steps, [6, 8, 75]);
    const before = await snapshot(cutoff);
    checkSteps(before.steps, [6, 8, 75]);
    assert.ok((await internal('overdue?asOf=' + date())).items.some(row => row.projectId === projectId && row.stepNo === 4));

    let saved;
    for (const [index, id] of ids.entries()) {
      if (index === 6 || index === 7) continue;
      saved = await save(path, 4, id, owner.accessToken, 'RED', index < 6 ? 1 : 0, note);
    }
    assert.deepEqual(saved.progress, { green: 0, total: 0, percent: 100 });
    const current = await live();
    checkSteps(current.steps, [0, 0, 100]);
    assert.equal(current.projectProgress, 75);
    assert.equal((await statistics(projectId)).progress, 75);
    const projects = await request('/projects', { token: owner.accessToken });
    assert.equal(projects.items.find(row => row.id === projectId).progress, 75);
    const after = await snapshot(date());
    checkSteps(after.steps, [0, 0, 100]);
    assert.deepEqual(await snapshot(cutoff), before);
    assert.ok(!(await internal('overdue?asOf=' + date())).items.some(row => row.projectId === projectId && row.stepNo >= 4));

    for (const id of ids) await save(path, 1, id, owner.accessToken, 'RED', 0, note);
    const fullyRejected = await statistics(projectId);
    assert.equal(fullyRejected.progress, 100);
    assert.equal(fullyRejected.counts.completedCitizens, 0);
    assert.equal(fullyRejected.rateLeaders[0].rate, 100);
    const employeeStats = await request(`/statistics/employees?employeeId=${owner.accountId}`, { token: director });
    assert.equal(employeeStats.items[0].completionRate, 100);
  },
};

for (const name of process.argv.length > 2 ? process.argv.slice(2) : Object.keys(scenarios)) {
  assert.ok(scenarios[name], `Unknown scenario: ${name}`);
  await scenarios[name]();
  console.log(`PASS ${name}`);
}
