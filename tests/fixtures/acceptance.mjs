import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { readFile } from 'node:fs/promises';
import { setTimeout as delay } from 'node:timers/promises';

export const origin = process.env.PTQD_TEST_ORIGIN || 'http://127.0.0.1:8080';
const settings = process.env.PTQD_TEST_SETTINGS || new URL('../../work/local/settings.json', import.meta.url);
export const config = JSON.parse((await readFile(settings, 'utf8')).replace(/^\uFEFF/, ''));
export const tag = randomUUID().slice(0, 8);

export async function request(path, { auth, method = 'GET', body, expected = 200, base = origin } = {}) {
  const headers = { 'Idempotency-Key': randomUUID() };
  if (auth) headers.Authorization = 'Bearer ' + auth.accessToken;
  if (body && !(body instanceof FormData)) headers['Content-Type'] = 'application/json';
  const response = await fetch(base + '/api/v1' + path, {
    method, headers, body: body instanceof FormData ? body : JSON.stringify(body), signal: AbortSignal.timeout(15000),
  });
  const payload = await response.json().catch(() => null);
  assert.equal(response.status, expected, method + ' ' + path + ': ' + JSON.stringify(payload?.message ?? payload?.code));
  return payload;
}

export const login = (username, password, expected = 200) =>
  request('/auth/login', { method: 'POST', body: { username, password }, expected });

export function directorLogin() {
  return login(config.BOOTSTRAP_DIRECTOR_USERNAME, config.BOOTSTRAP_DIRECTOR_PASSWORD);
}

export async function employee(director, label) {
  const username = 'uat-' + tag + '-' + label;
  const password = randomUUID() + 'Aa!1';
  await request('/accounts', { auth: director, method: 'POST', expected: 201,
    body: { username, initialPassword: password, role: 'EMPLOYEE', fullName: username } });
  return { ...await login(username, password), username, password };
}

export function createProject(auth, name) {
  return request('/projects', { auth, method: 'POST', body: { name }, expected: 201 });
}

export function joinProject(auth, project) {
  return request('/projects/' + project.projectId + '/memberships/self', {
    auth, method: 'POST', body: { confirmationRef: project.identityKey }, expected: 201,
  });
}

export async function approveSchedule(path, owner, director) {
  const startsAt = new Date(Date.now() - 86400000).toISOString();
  const endsAt = new Date(Date.now() + 86400000).toISOString();
  const steps = Array.from({ length: 12 }, (_, index) => ({ stepNo: index + 1, startsAt, endsAt }));
  const draft = await request(path + '/schedule-draft', { auth: owner, method: 'PUT', body: { steps } });
  const schedule = '/schedules/' + draft.scheduleId;
  const submitted = await request(schedule + '/submit', { auth: owner, method: 'POST', body: { version: draft.version } });
  await request(schedule + '/approve', { auth: director, method: 'POST', body: { version: submitted.version } });
}

export const csvHeaders = ['identityKey', 'fullName', 'address', 'locality', 'mapSheet', 'parcelNo', 'areaM2'];
export const csv = rows => Buffer.from([csvHeaders, ...rows].map(row => row.join(',')).join('\r\n'));
export const sampleRow = (code, name, parcel) => [code, name, 'Địa chỉ mẫu', 'Địa bàn mẫu', '01', parcel, '20'];
export function fileForm(name, bytes) {
  const form = new FormData();
  form.set('file', new Blob([bytes]), name);
  return form;
}

export async function waitForBatch(auth, batchPath, status, minRevision = 0) {
  for (let attempt = 0; attempt < 120; attempt++) {
    const state = await request(batchPath, { auth });
    assert.ok(state.status !== 'FAILED' && !state.error, JSON.stringify(state.error));
    if (state.status === status && state.revision >= minRevision) return state;
    await delay(350);
  }
  throw new Error('Lô chưa chuyển sang ' + status);
}
