import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { existsSync } from 'node:fs';
import { readFile } from 'node:fs/promises';
import { chromium } from 'playwright-core';

const config = JSON.parse((await readFile(new URL('../../work/local/settings.json', import.meta.url), 'utf8')).replace(/^\uFEFF/, ''));
const web = process.env.PTQD_WEB_URL || 'http://127.0.0.1:5173';
const executablePath = process.env.PTQD_CHROME || [
  'C:/Program Files/Google/Chrome/Application/chrome.exe',
  'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
].find(existsSync);
assert.ok(executablePath, 'Chrome or Edge is required');
const name = `progress-ui-${randomUUID().slice(0, 8)}`;
const password = randomUUID() + 'Aa!1';
const household = `Hộ mẫu ${name}`;
const note = 'Không đồng ý với phương án mẫu';
const director = { username: config.BOOTSTRAP_DIRECTOR_USERNAME, password: config.BOOTSTRAP_DIRECTOR_PASSWORD };
const browser = await chromium.launch({ executablePath, headless: true });

try {
  const page = await browser.newPage({ viewport: { width: 1440, height: 900 } });
  page.setDefaultTimeout(10000);
  const errors = [];
  page.on('pageerror', error => errors.push(error.message));
  const button = (label, scope = page) => scope.getByRole('button', { name: label, exact: true });
  const stepPanel = step => page.locator('section').filter({
    has: page.getByRole('heading', { name: `Bước ${step} · Người dân và thửa đất`, exact: true }),
  });
  async function post(path, data, auth) {
    const headers = { 'Idempotency-Key': randomUUID() };
    if (auth) headers.Authorization = `Bearer ${auth.accessToken}`;
    const response = await page.request.post(web + '/api/v1' + path, { data, headers });
    assert.ok(response.ok(), `${path}: HTTP ${response.status()}`);
    return response.json();
  }
  async function signIn(username, password) {
    await page.goto(web + '/#projects');
    await page.getByLabel('Tên đăng nhập', { exact: true }).fill(username);
    await page.getByLabel('Mật khẩu', { exact: true }).fill(password);
    const login = page.waitForResponse(r => r.url().endsWith('/api/v1/auth/login') && r.request().method() === 'POST');
    await button('Đăng nhập').click();
    assert.equal((await login).status(), 200);
  }

  const directorAuth = await post('/auth/login', director);
  await post('/accounts', { username: name, initialPassword: password, role: 'EMPLOYEE', fullName: name }, directorAuth);
  const ownerAuth = await post('/auth/login', { username: name, password });
  const { projectId } = await post('/projects', { name }, ownerAuth);
  const project = `/projects/${projectId}`;
  await post(project + '/citizens', { fullName: household }, ownerAuth);
  const steps = Array.from({ length: 12 }, (_, i) => ({ stepNo: i + 1,
    startsAt: new Date(Date.now() - 86400000).toISOString(), endsAt: new Date(Date.now() + 86400000).toISOString() }));
  const draft = await page.request.put(web + '/api/v1' + project + '/schedule-draft', { data: { steps },
    headers: { Authorization: `Bearer ${ownerAuth.accessToken}` } });
  assert.ok(draft.ok(), `schedule draft: HTTP ${draft.status()}`);
  const { scheduleId, version } = await draft.json();
  const submitted = await post(`/schedules/${scheduleId}/submit`, { version }, ownerAuth);
  await post(`/schedules/${scheduleId}/approve`, { version: submitted.version }, directorAuth);

  await signIn(name, password);
  await button('Mở dự án').click();
  await page.getByRole('button', { name: /^Bước 4 :/ }).click();
  const employeeStep = stepPanel('04');
  await button('Từ chối', employeeStep).click();
  const rejection = page.getByRole('dialog', { name: `Từ chối · ${household}` });
  await rejection.getByLabel('Lý do từ chối', { exact: true }).fill(note);
  await button('Xác nhận từ chối', rejection).click();
  await employeeStep.getByText(note, { exact: true }).waitFor();
  await button('Bước 05', employeeStep).click();
  const employeeNext = stepPanel('05');
  await employeeNext.getByText('Đã khóa (Bước 04)', { exact: true }).waitFor();
  await employeeNext.getByText(note, { exact: true }).waitFor();

  await button('Đăng xuất').click();
  await page.getByRole('heading', { name: 'Đăng nhập' }).waitFor();
  await signIn(director.username, director.password);
  await page.getByLabel('Tìm nhân viên').fill(name);
  await button('Xem dự án', page.getByRole('row').filter({ hasText: name })).click();
  await button('Mở dự án', page.getByRole('row').filter({ hasText: name })).click();
  await page.getByRole('button', { name: /^Bước 4 :/ }).click();
  const directorStep = stepPanel('04');
  const citizen = directorStep.getByRole('row').filter({ hasText: household });
  await citizen.getByText('Từ chối / vướng mắc', { exact: true }).waitFor();
  await directorStep.getByLabel('Kết quả').selectOption('RED');
  await button('Chi tiết', citizen).click();
  const record = page.getByRole('dialog', { name: household });
  await record.getByText(note, { exact: true }).waitFor();
  assert.equal(await button('Lưu kết quả', record).count(), 0);
  await page.keyboard.press('Escape');
  await directorStep.getByLabel('Kết quả').selectOption('GREEN');
  const empty = 'Không có hồ sơ phù hợp trong bước này.';
  await directorStep.getByText(empty, { exact: true }).waitFor();
  await page.getByRole('button', { name: /^Bước 5 :/ }).click();
  await stepPanel('05').getByText(empty, { exact: true }).waitFor();
  assert.deepEqual(errors, []);
  console.log('PASS A2 browser: employee and director, steps 4/5, RED/GREEN filters, read-only note');
} finally {
  await browser.close();
}
