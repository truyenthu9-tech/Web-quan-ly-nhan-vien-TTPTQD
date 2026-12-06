import assert from 'node:assert/strict';
import { readFile, writeFile } from 'node:fs/promises';
import { createProject, directorLogin, employee, joinProject, request, tag } from '../fixtures/acceptance.mjs';

const [phase, file] = process.argv.slice(2);
assert.ok(['baseline', 'compare'].includes(phase) && file, 'Specify baseline or compare and a fixture result file');
const auth = await directorLogin();
const summary = '/statistics/employees';
const projects = '/statistics/projects';
const measure = async run => {
  const durations = [];
  let result;
  for (let index = 0; index < 6; index++) {
    const start = performance.now();
    result = await run();
    if (index) durations.push(performance.now() - start);
  }
  return { ...result, milliseconds: Math.round(durations.sort((a, b) => a - b)[2]) };
};

async function measureStatistics() {
  return measure(async () => {
    const { asOf, items } = await request(summary, { auth });
    let requests = 1;
    const rows = await Promise.all(items.map(async ({ lateSteps, dueSteps, ...item }) => {
      if (phase === 'compare') {
        assert.ok(Number.isSafeInteger(lateSteps) && Number.isSafeInteger(dueSteps));
        return { ...item, lateSteps, dueSteps };
      }
      const active = item.history.filter(project => !project.endedAt);
      requests += active.length;
      const responses = await Promise.all(active.map(project => request(
        `/projects/${project.projectId}/steps?employeeId=${item.employeeId}`, { auth },
      )));
      const steps = responses.flatMap(response => response.steps).filter(step => step.total > 0);
      return { ...item,
        lateSteps: steps.filter(step => step.overdue && step.green < step.total).length,
        dueSteps: steps.filter(step => step.overdue || (step.end && Date.parse(step.end) <= Date.parse(asOf))).length,
      };
    }));
    return { requests, rows };
  });
}

const projectsPage = async query => measure(async () => {
  const { asOf, ...page } = await request(projects + query, { auth });
  return { requests: 1, page };
});

if (phase === 'baseline') {
  assert.equal((await request(projects, { auth })).total, 0, 'Use a fresh, isolated fixture database');
  const a = await employee(auth, 'stats-a');
  const b = await employee(auth, 'stats-b');
  await request(summary, { auth: a, expected: 403 });
  let one;
  let oneProject;
  let firstProject;
  let queuedProject;
  for (let index = 0; index < 10; index++) {
    const name = `Thống kê giả ${tag} ${index}`;
    const project = await createProject(a, name);
    const path = '/projects/' + project.projectId;
    await joinProject(b, project);
    let citizen;
    for (const person of [a, b]) {
      const household = await request(path + '/citizens', { auth: person, method: 'POST', body: { fullName: 'Hộ thử thống kê' } });
      if (person === a) citizen = household.projectCitizenId;
    }
    const startsAt = new Date(Date.now() - 48 * 3600000).toISOString();
    const endsAt = new Date(Date.now() + (index === 5 ? 24 : -1) * 3600000).toISOString();
    if (index !== 6) {
      const steps = Array.from({ length: 12 }, (_, step) => ({ stepNo: step + 1, startsAt, endsAt }));
      const draft = await request(path + '/schedule-draft', { auth: a, method: 'PUT', body: { steps } });
      const schedule = '/schedules/' + draft.scheduleId;
      if (index !== 8) {
        const submitted = await request(schedule + '/submit', { auth: a, method: 'POST', body: { version: draft.version } });
        if (index !== 7) await request(schedule + '/approve', { auth, method: 'POST', body: { version: submitted.version } });
        else queuedProject = { id: project.projectId, name };
      }
      if (index === 0 || index === 1) await request(`${path}/steps/1/citizens/${citizen}/result`, { auth: a, method: 'PUT',
        body: { status: index === 0 ? 'GREEN' : 'RED', note: 'Kết quả mẫu', version: 0 } });
    }
    if (index === 0) {
      firstProject = project.projectId;
      one = await measureStatistics();
      oneProject = await projectsPage('?size=1');
    }
  }
  const ten = await measureStatistics();
  const tenProjects = await projectsPage('');
  assert.equal(tenProjects.page.items.length, 10);
  assert.equal(one.requests, 3);
  assert.equal(ten.requests, 21);
  assert.deepEqual(one.rows.map(row => row.lateSteps).sort(), [11, 12]);
  await writeFile(file, JSON.stringify({ firstProject, queuedProject, one, oneProject, ten, tenProjects }, null, 2));
  console.log(`Baseline employees: ${one.requests} requests / ${one.milliseconds} ms (1 project), ${ten.requests} requests / ${ten.milliseconds} ms (10 projects).`);
  console.log(`Baseline projects: ${oneProject.milliseconds} ms (1 row), ${tenProjects.milliseconds} ms (10 rows).`);
} else {
  const before = JSON.parse(await readFile(file, 'utf8'));
  const ten = await measureStatistics();
  const oneProject = await projectsPage('?size=1');
  const tenProjects = await projectsPage('');
  assert.deepEqual(ten.rows, before.ten.rows);
  assert.deepEqual(oneProject.page.items, before.oneProject.page.items);
  assert.deepEqual(tenProjects.page, before.tenProjects.page);
  assert.equal((await request(projects + '?projectId=' + before.firstProject, { auth })).items.length, 1);
  assert.deepEqual((await request(projects + '?page=999', { auth })).items, []);
  assert.deepEqual((await request(summary + '?from=2020-01-01&to=2020-01-02', { auth })).items, []);
  await request(summary + '?from=2020-02-01&to=2020-01-01', { auth, expected: 422 });
  await request(projects + '?size=201', { auth, expected: 400 });
  const queued = (await request('/schedules?status=SUBMITTED', { auth })).items;
  assert.equal(queued.find(item => item.projectId === before.queuedProject.id)?.projectName, before.queuedProject.name);
  console.log(`Updated employees: ${ten.requests} request / ${ten.milliseconds} ms (10 projects). Same rows on the same fixture.`);
  console.log(`Updated projects: ${oneProject.milliseconds} ms (1 row), ${tenProjects.milliseconds} ms (10 rows). Same ranking and totals.`);
  console.log('Project/date filters, empty pages, invalid date/page and schedule names passed.');
}
