import assert from 'node:assert/strict';
import { existsSync } from 'node:fs';
import { chromium } from 'playwright-core';
import { spreadsheet } from '../../tests/fixtures/office.mjs';
import { approveSchedule, config, createProject, csv, csvHeaders, directorLogin, employee,
  joinProject, login, request, sampleRow, tag } from '../../tests/fixtures/acceptance.mjs';

const web = process.env.PTQD_WEB_URL || 'http://127.0.0.1:5173';
const executablePath = process.env.PTQD_CHROME || [
  'C:/Program Files/Google/Chrome/Application/chrome.exe',
  'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
].find(existsSync);
const director = await directorLogin();
const a = await employee(director, 'a');
const b = await employee(director, 'b');
const projectName = 'Dự án nghiệm thu ' + tag;
const paginationName = 'Dự án phân trang ' + tag;
const project = await createProject(a, projectName);
const path = '/projects/' + project.projectId;
const pagination = await createProject(a, paginationName);
const pages = '/projects/' + pagination.projectId;
const bMember = await joinProject(b, pagination);
await joinProject(b, project);
await approveSchedule(path, a, director);
await approveSchedule(pages, a, director);
await login(a.username, 'invalid-fixture-password', 401);
for (let i = 1; i <= 5; i++) {
  await request(path + '/citizens', { auth: b, method: 'POST', body: { fullName: 'Hộ nhóm B ' + i } });
}

const browser = await chromium.launch({ executablePath, headless: true });
try {
  const page = await browser.newPage({ viewport: { width: 1440, height: 900 } });
  page.setDefaultTimeout(12000);
  const errors = [];
  page.on('pageerror', error => errors.push(error.message));
  const button = (label, scope = page) => scope.getByRole('button', { name: label, exact: true });
  const row = (scope, name) => scope.getByRole('row').filter({ has: page.getByText(name, { exact: true }) });
  const section = heading => page.locator('section').filter({ has: page.getByRole('heading', { name: heading, exact: true }) });
  const citizens = () => section('Bước 04 · Người dân và thửa đất');
  const importRows = () => section('Dữ liệu đã trích xuất');
  async function currentPage(scope, indicator) {
    try {
      await scope.locator('.pagination').getByText(indicator, { exact: true }).waitFor();
    } catch (failure) {
      throw new Error('Trang ' + indicator + ' · Giao diện hiện tại: ' + await scope.innerText(), { cause: failure });
    }
  }
  const fileInput = page.getByLabel('Tệp Excel, Word hoặc CSV', { exact: true });
  const selectFile = (name, bytes, mimeType = 'text/csv') => fileInput.setInputFiles({ name, mimeType, buffer: bytes });
  const step4 = () => page.getByRole('button', { name: /^Bước 4 :/ }).click();
  const waitStepRows = (projectPath, filters) => page.waitForResponse(response => {
    const url = new URL(response.url());
    return url.pathname === '/api/v1' + projectPath + '/steps/4/citizens' && response.ok()
      && Object.entries(filters).every(([key, value]) => url.searchParams.get(key) === value);
  });

  async function signIn(credentials) {
    await page.goto(web + '/#projects');
    await page.getByLabel('Tên đăng nhập', { exact: true }).fill(credentials.username);
    await page.getByLabel('Mật khẩu', { exact: true }).fill(credentials.password);
    const result = page.waitForResponse(response => response.url().endsWith('/auth/login') && response.request().method() === 'POST');
    await button('Đăng nhập').click();
    assert.equal((await result).status(), 200);
  }

  async function upload(name, bytes, mimeType) {
    const inspected = page.waitForResponse(response => response.url().endsWith('/imports/inspect') && response.status() === 200);
    await selectFile(name, bytes, mimeType);
    await inspected;
    const uploaded = page.waitForResponse(response => response.url().endsWith('/imports') && response.status() === 202);
    await button('Tải lên và trích xuất').click();
    await importRows().getByRole('button', { name: 'Sửa', exact: true }).first().waitFor();
    return (await (await uploaded).json()).batchId;
  }

  const editDraft = async (name, code, expected = 200) => {
    await button('Sửa', row(importRows(), name)).click();
    const dialog = page.getByRole('dialog', { name, exact: true });
    const field = dialog.getByLabel('Mã hồ sơ', { exact: true });
    assert.equal(await field.isEditable(), true);
    await field.fill(code);
    const requestDone = page.waitForResponse(r => r.request().method() === 'PATCH' && r.url().includes('/rows/'));
    await button('Lưu', dialog).click();
    assert.equal((await requestDone).status(), expected);
    if (expected === 200) await dialog.waitFor({ state: 'hidden' });
    return { dialog, field };
  };

  async function reject(name, note) {
    await button('Từ chối', row(citizens(), name)).click();
    const dialog = page.getByRole('dialog', { name: 'Từ chối · ' + name });
    await dialog.getByLabel('Lý do từ chối', { exact: true }).fill(note);
    await button('Xác nhận từ chối', dialog).click();
    await row(citizens(), name).getByText(note, { exact: true }).waitFor();
  }

  async function viewAsDirector(person, name, inDetail = false) {
    if (inDetail) await button('Về danh sách').click();
    await page.getByLabel('Tìm nhân viên').fill(person.username);
    await button('Xem dự án', row(page, person.username)).click();
    await button('Mở dự án', row(page, name)).click();
    await step4();
  }

  await signIn(a);
  await button('Mở dự án', row(page, projectName)).click();
  await button('Nhập tài liệu').click();
  await selectFile('fixture-invalid.xlsx', Buffer.from('fixture'), 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet');
  await page.getByRole('alert').filter({ hasText: 'Loại tệp không khớp nội dung' }).waitFor();
  const name = 'Hộ nhóm A 01';
  const goodCode = tag + '-A01';
  const sourceRows = [sampleRow(tag + '-WRONG', name, '01'), sampleRow(tag + '-A02', 'Hộ nhóm A 02', '02'),
    sampleRow(tag + '-A03', 'Hộ nhóm A 03', '03')];
  const batchId = await upload('fixture-nghiem-thu.xlsx', spreadsheet([csvHeaders, ...sourceRows]),
    'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet');
  // A failed save must preserve the exact string still being edited.
  await page.route('**/api/v1/imports/' + batchId + '/rows/*', route => route.fulfill({
    status: 503, contentType: 'application/json', body: JSON.stringify({ message: 'Lỗi tạm thời kiểm thử' }),
  }), { times: 1 });
  const failed = await editDraft(name, '  ' + goodCode + '  ', 503);
  await failed.dialog.getByRole('alert').getByText('Lỗi tạm thời kiểm thử').waitFor();
  assert.equal(await failed.field.inputValue(), '  ' + goodCode + '  ');
  await button('Hủy', failed.dialog).click();
  await editDraft(name, sourceRows[1][0]);
  await button('Kiểm tra trước khi nhập', importRows()).click();
  const issues = page.getByRole('list', { name: 'Kết quả kiểm tra' });
  await issues.getByText(name + ' · Thông tin hồ sơ không khớp với mã người dân.', { exact: true }).waitFor();
  await editDraft(name, ' ' + goodCode + ' ');
  await button('Sửa', row(importRows(), name)).click();
  const corrected = page.getByRole('dialog', { name, exact: true });
  assert.equal(await corrected.getByLabel('Mã hồ sơ', { exact: true }).inputValue(), goodCode);
  await corrected.getByText('Đối chiếu dữ liệu gốc trong tài liệu').waitFor();
  await button('Hủy', corrected).click();
  await button('Kiểm tra trước khi nhập', importRows()).click();
  await importRows().getByText('Tất cả 3 dòng chưa xác nhận đều hợp lệ và không bị trùng lặp.').waitFor();
  await importRows().getByRole('checkbox', { name: 'Chọn tất cả dòng hợp lệ trong lô' }).check();
  await button('Xác nhận 3 dòng đã chọn').click();
  await importRows().getByText('Đã xác nhận', { exact: true }).waitFor();
  await button('Xem chi tiết', row(importRows(), name)).click();
  const locked = page.getByRole('dialog', { name, exact: true });
  assert.equal(await locked.getByLabel('Mã hồ sơ', { exact: true }).isEditable(), false);
  await page.keyboard.press('Escape');
  const before = (await request(path + '/steps/4/citizens', { auth: a })).items.find(item => item.fullName === name);
  assert.equal(before.identityKey, goodCode);
  const resultPath = path + '/steps/4/citizens/' + before.projectCitizenId + '/result';
  await button('Quay lại dự án').click();
  await step4();
  const note = 'Hộ mẫu chưa đồng ý phương án';
  await reject(name, note);
  await request(resultPath, { auth: a, method: 'PUT', body: { version: before.resultVersion, status: 'GREEN' }, expected: 409 });
  await request(resultPath, { auth: director, method: 'PUT', body: { version: before.resultVersion + 1, status: 'GREEN' }, expected: 403 });
  const stat = (await request('/statistics/projects?projectId=' + project.projectId, { auth: director })).items[0];
  assert.deepEqual([stat.projectId, stat.population, stat.counts.population], [project.projectId, 8, 8]);
  console.log('PASS B2/B4 employee UI: Office failure, upload, draft conflict and recovery from failed save, source, validate, confirm, exact code, result and stale 409');

  await button('Quay lại quy trình 12 bước').click();
  await button('Về danh sách').click();
  await button('Mở dự án', row(page, paginationName)).click();
  await button('Nhập tài liệu').click();
  const pageRows = Array.from({ length: 22 }, (_, i) => {
    const index = String(i + 1).padStart(2, '0');
    return sampleRow(tag + '-P' + index, 'Hộ phân trang ' + index, index);
  });
  await upload('fixture-phan-trang.csv', csv(pageRows));
  const draftSearch = importRows().getByRole('searchbox', { name: 'Tìm dòng nhập' });
  await draftSearch.fill('Hộ phân trang');
  await currentPage(importRows(), '1/3');
  await button('Trang sau', importRows()).click();
  await currentPage(importRows(), '2/3');
  await editDraft('Hộ phân trang 11', tag + '-P11-MOI');
  await row(importRows(), 'Hộ phân trang 11').getByText(new RegExp(tag + '-P11-MOI')).waitFor();
  await currentPage(importRows(), '2/3');
  assert.equal(await draftSearch.inputValue(), 'Hộ phân trang');
  await draftSearch.fill('Hộ phân trang 11');
  await currentPage(importRows(), '1/1');
  await draftSearch.fill('');
  await currentPage(importRows(), '1/3');
  await importRows().getByRole('checkbox', { name: 'Chọn tất cả dòng hợp lệ trong lô' }).check();
  await button('Xác nhận 22 dòng đã chọn').click();
  await importRows().getByText('Đã xác nhận', { exact: true }).waitFor();
  const people = (await request(pages + '/steps/4/citizens?size=50', { auth: a })).items;
  assert.equal(people.length, 22);
  const update = (person, status, note) => request(pages + '/steps/4/citizens/' + person.projectCitizenId + '/result', {
    auth: a, method: 'PUT', body: { status, note, version: person.resultVersion },
  });
  for (const person of people) await update(person, 'RED', 'Lý do phân trang cũ');
  await button('Quay lại dự án').click();
  await step4();
  const search = citizens().getByRole('searchbox', { name: 'Tìm người dân' });
  const employeeFiltered = waitStepRows(pages, { search: 'phân trang', status: 'RED', page: '0' });
  await search.fill('phân trang');
  await citizens().getByLabel('Tình trạng').selectOption('RED');
  await employeeFiltered;
  await currentPage(citizens(), '1/3');
  await button('Trang sau', citizens()).click();
  await reject('Hộ phân trang 11', 'Nhân viên sửa trên trang 2');
  await currentPage(citizens(), '2/3');
  assert.equal(await search.inputValue(), 'phân trang');
  assert.equal(await citizens().getByLabel('Tình trạng').inputValue(), 'RED');
  await citizens().getByLabel('Tình trạng').selectOption('');
  await currentPage(citizens(), '1/3');
  console.log('PASS B1 employee and import UI: >2 pages, save on page 2, keep filters, render new data, reset page for changed filters');

  await button('Đăng xuất').click();
  await signIn({ username: config.BOOTSTRAP_DIRECTOR_USERNAME, password: config.BOOTSTRAP_DIRECTOR_PASSWORD });
  await viewAsDirector(a, projectName);
  const uiA = citizens().getByRole('row');
  await row(citizens(), name).waitFor();
  assert.equal(await uiA.count() - 1, 3);
  await citizens().getByLabel('Kết quả').selectOption('RED');
  await button('Chi tiết', row(citizens(), name)).click();
  const record = page.getByRole('dialog', { name });
  await record.getByText(note, { exact: true }).waitFor();
  assert.equal(await button('Lưu kết quả', record).count(), 0);
  await page.keyboard.press('Escape');
  await citizens().getByLabel('Kết quả').selectOption('GREEN');
  await citizens().getByText('Không có hồ sơ phù hợp trong bước này.').waitFor();
  await viewAsDirector(b, projectName, true);
  await row(citizens(), 'Hộ nhóm B 5').waitFor();
  assert.equal(await citizens().getByRole('row').count() - 1, 5);
  console.log('PASS B4 director UI/API: 3+5 households in employee scopes, population 8 in both API fields, filter RED/GREEN, read-only reason and 403');

  await viewAsDirector(a, paginationName, true);
  const directorSearch = citizens().getByRole('searchbox', { name: 'Tìm người dân' });
  const directorFiltered = waitStepRows(pages, { search: 'phân trang', status: 'RED', page: '0' });
  await directorSearch.fill('phân trang');
  await citizens().getByLabel('Kết quả').selectOption('RED');
  await directorFiltered;
  await currentPage(citizens(), '1/3');
  await button('Trang sau', citizens()).click();
  await currentPage(citizens(), '2/3');
  const latest = (await request(pages + '/steps/4/citizens?size=50', { auth: a })).items.find(item => item.fullName === 'Hộ phân trang 11');
  const newNote = 'Dữ liệu mới trong lần làm mới';
  await update(latest, 'RED', newNote);
  const refreshed = waitStepRows(pages, { search: 'phân trang', status: 'RED', page: '1' });
  await button('Làm mới tiến độ').click();
  await refreshed;
  await button('Chi tiết', row(citizens(), latest.fullName)).click();
  await page.getByRole('dialog', { name: latest.fullName }).getByText(newNote, { exact: true }).waitFor();
  await page.keyboard.press('Escape');
  assert.equal(await directorSearch.inputValue(), 'phân trang');
  assert.equal(await citizens().getByLabel('Kết quả').inputValue(), 'RED');
  await currentPage(citizens(), '2/3');
  const thirdPage = waitStepRows(pages, { search: 'phân trang', status: 'RED', page: '2' });
  await button('Trang sau', citizens()).click();
  const thirdResponse = await thirdPage;
  const thirdData = await thirdResponse.json();
  assert.deepEqual([thirdResponse.status(), thirdData.total, thirdData.items?.length], [200, 22, 2]);
  await currentPage(citizens(), '3/3');
  const transfer = person => request(pages + '/citizens/' + person.projectCitizenId + '/transfer', {
    auth: director, method: 'POST', body: { fromMembershipId: pagination.membershipId, toMembershipId: bMember.membershipId },
  });
  await transfer(people.find(person => person.fullName === 'Hộ phân trang 22'));
  await button('Làm mới tiến độ').click();
  await currentPage(citizens(), '3/3');
  await row(citizens(), 'Hộ phân trang 22').waitFor({ state: 'hidden' });
  assert.equal(await citizens().getByRole('row').count(), 2);
  await transfer(people.find(person => person.fullName === 'Hộ phân trang 21'));
  await button('Làm mới tiến độ').click();
  await currentPage(citizens(), '2/2');
  await citizens().getByLabel('Kết quả').selectOption('');
  await currentPage(citizens(), '1/2');
  assert.deepEqual(errors, []);
  console.log('PASS B1 director UI: refresh page 2, new note, one row on last page, clamp after removing it, filter resets to first page');
} finally {
  await browser.close();
}
