import { chromium } from 'playwright-core';
import assert from 'node:assert/strict';
import { mkdir, readFile } from 'node:fs/promises';
import { existsSync } from 'node:fs';
import { randomBytes } from 'node:crypto';
import { join } from 'node:path';
import { spreadsheet } from '../../tests/fixtures/office.mjs';

const settings = JSON.parse((await readFile(new URL('../../work/local/settings.json', import.meta.url), 'utf8')).replace(/^\uFEFF/, ''));
const executablePath = process.env.PTQD_CHROME || [
  'C:/Program Files/Google/Chrome/Application/chrome.exe',
  'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
].find(existsSync);
assert.ok(executablePath, 'Chrome or Edge is required');
const screenshots = process.env.PTQD_UI_SCREENSHOTS;
const web = process.env.PTQD_WEB_URL || 'http://127.0.0.1:5173';
if (screenshots) await mkdir(screenshots, { recursive: true });
const browser = await chromium.launch({ executablePath, headless: true });

try {
  const page = await browser.newPage({ viewport: { width: 1440, height: 900 }, reducedMotion: 'reduce' });
  page.setDefaultTimeout(15000);
  const errors = [];
  page.on('pageerror', cause => errors.push(cause.message));
  const button = (name, scope = page) => scope.getByRole('button', { name, exact: true });
  const capture = name => screenshots ? page.screenshot({ path: join(screenshots, name + '.png') }) : Promise.resolve();
  const noOverflow = async () => {
    const horizontalOverflow = await page.evaluate(() => document.documentElement.scrollWidth > innerWidth);
    assert.equal(horizontalOverflow, false, 'Horizontal page overflow');
  };
  async function signIn(username, password, landing = 'projects') {
    await page.goto(web + '/#' + landing);
    await page.getByLabel('Tên đăng nhập', { exact: true }).fill(username);
    await page.getByLabel('Mật khẩu', { exact: true }).fill(password);
    await button('Đăng nhập').click();
  }
  async function logout() {
    const mobileMenu = button('Mở điều hướng');
    if (await mobileMenu.isVisible()) await mobileMenu.click();
    await button('Đăng xuất').click();
    await page.getByRole('heading', { name: 'Đăng nhập' }).waitFor();
  }

  await page.goto(web);
  await page.getByRole('heading', { name: 'Đăng nhập' }).waitFor();
  await capture('login-desktop');
  await signIn(settings.BOOTSTRAP_DIRECTOR_USERNAME, settings.BOOTSTRAP_DIRECTOR_PASSWORD);
  await page.getByRole('heading', { name: 'Theo dõi nhân viên' }).waitFor();
  await page.getByRole('table').first().waitFor();
  await page.locator('.stat-card strong').first().filter({ hasText: /^\d+$/ }).waitFor();
  assert.equal(await page.getByRole('link', { name: 'Theo dõi nhân viên' }).getAttribute('aria-current'), 'page');
  await noOverflow();
  await capture('director-desktop');
  await page.getByRole('link', { name: 'Thống kê', exact: true }).click();
  await button('Theo dự án').click();
  await page.getByRole('columnheader', { name: 'Dự án', exact: true }).waitFor();
  await page.goBack();
  await page.getByRole('heading', { name: 'Theo dõi nhân viên' }).waitFor();
  await page.getByRole('link', { name: 'Thông báo và báo cáo', exact: true }).click();
  await page.getByRole('heading', { name: 'Lịch sử báo cáo tuần' }).waitFor();
  await button('Mở báo cáo').first().click();
  await page.getByRole('dialog', { name: /Báo cáo tuần · / }).waitFor();
  await page.keyboard.press('Escape');
  assert.equal(await button('Mở báo cáo').first().evaluate(node => document.activeElement === node), true);
  await logout();

  await page.setViewportSize({ width: 375, height: 812 });
  await signIn(settings.BOOTSTRAP_ADMIN_USERNAME, settings.BOOTSTRAP_ADMIN_PASSWORD, 'accounts');
  await page.getByRole('heading', { name: 'Tài khoản', exact: true }).waitFor();
  await button('Mở điều hướng').click();
  const menu = page.getByRole('dialog', { name: 'Điều hướng' });
  await menu.getByRole('link', { name: 'Quản lý tài khoản' }).waitFor();
  assert.equal(await menu.getByRole('link', { name: 'Thống kê' }).count(), 0);
  await page.keyboard.press('Escape');
  await noOverflow();
  await capture('admin-mobile');
  await page.setViewportSize({ width: 768, height: 1024 });
  await noOverflow();
  await page.setViewportSize({ width: 812, height: 375 });
  await noOverflow();

  const tag = randomBytes(5).toString('hex');
  const employee = 'browser-' + tag;
  const password = randomBytes(24).toString('base64url') + 'A!';
  await button('Cấp tài khoản').click();
  const accountForm = page.getByRole('dialog', { name: 'Cấp tài khoản' });
  await accountForm.getByLabel('Tên đăng nhập', { exact: true }).fill(employee);
  await accountForm.getByLabel('Họ tên', { exact: true }).fill('Nhân viên thử ' + tag);
  await accountForm.getByLabel('Mật khẩu ban đầu', { exact: true }).fill(password);
  await button('Tạo tài khoản', accountForm).click();
  await page.getByRole('status').filter({ hasText: 'Tài khoản đã được tạo.' }).waitFor();
  await logout();

  await signIn(employee, password);
  await page.getByRole('heading', { name: 'Dự án của tôi' }).waitFor();
  await button('Tạo dự án').click();
  const projectForm = page.getByRole('dialog', { name: 'Tạo dự án mới' });
  const projectName = 'Dự án thử giao diện ' + tag;
  await projectForm.getByLabel('Tên dự án', { exact: true }).fill(projectName);
  await projectForm.getByLabel('Số hiệu văn bản', { exact: true }).fill('VB-' + tag);
  const createResponse = page.waitForResponse(response => response.url().endsWith('/api/v1/projects') && response.request().method() === 'POST');
  await button('Tạo dự án', projectForm).click();
  const { projectId, identityKey } = await (await createResponse).json();
  assert.ok(projectId);
  assert.match(String(identityKey), /^\d+$/);
  await button('Mở dự án').click();
  await page.getByRole('heading', { name: 'Quy trình 12 bước' }).waitFor();
  await page.locator('.step-row:disabled').last().waitFor();
  assert.equal(await page.locator('.step-row:disabled').count(), 12);
  await noOverflow();
  await capture('project-landscape');

  await button('Lịch trình').click();
  await page.getByRole('heading', { name: 'Lịch trình chung của dự án' }).waitFor();
  const dates = page.getByPlaceholder('dd/mm/yy', { exact: true });
  await dates.last().waitFor();
  assert.equal(await dates.count(), 24);
  const day = delta => new Intl.DateTimeFormat('en-GB', {
    timeZone: 'Asia/Ho_Chi_Minh', day: '2-digit', month: '2-digit', year: '2-digit',
  }).format(new Date(Date.now() + delta * 86400000));
  const yesterday = day(-1);
  const today = day(0);
  for (let i = 0; i < 24; i++) await dates.nth(i).fill(i === 0 ? yesterday : today);
  await button('Lưu lịch nháp').click();
  await button('Gửi Giám đốc duyệt').click();
  await page.locator('.badge').filter({ hasText: /^Chờ duyệt$/ }).waitFor();

  await button('Nhập tài liệu').click();
  await page.getByLabel('Tệp Excel, Word hoặc CSV').setInputFiles({
    name: 'browser-fixture.xlsx',
    mimeType: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
    buffer: Buffer.from(spreadsheet([
      ['identityKey', 'fullName', 'locality', 'mapSheet', 'parcelNo', 'areaM2'],
      ['ui-' + tag, 'Hồ sơ thử trình duyệt', 'Địa bàn thử', '001', '015', '42'],
    ])),
  });
  await button('Tải lên và trích xuất').click();
  await button('Sửa').click();
  const draft = page.getByRole('dialog', { name: 'Hồ sơ thử trình duyệt' });
  await draft.getByLabel('Diện tích dự kiến thu hồi', { exact: true }).fill('43');
  await button('Lưu', draft).click();
  await page.getByRole('checkbox', { name: 'Chọn Hồ sơ thử trình duyệt' }).check();
  await button('Xác nhận 1 dòng đã chọn').click();
  await page.locator('.badge').filter({ hasText: /^Đã xác nhận$/ }).first().waitFor();
  await noOverflow();
  await capture('import-landscape');

  await logout();
  await page.setViewportSize({ width: 1024, height: 768 });
  await signIn(settings.BOOTSTRAP_DIRECTOR_USERNAME, settings.BOOTSTRAP_DIRECTOR_PASSWORD);
  await page.getByRole('link', { name: 'Lịch chờ duyệt', exact: true }).click();
  const queue = page.getByRole('region', { name: 'Lịch đang chờ duyệt' });
  const schedule = queue.getByRole('row').filter({ hasText: new RegExp(projectName + '|' + projectId) });
  for (let index = 0; index < 20; index++) {
    await queue.waitFor();
    if (await schedule.isVisible()) break;
    if (await button('Trang sau').count() && await button('Trang sau').isEnabled()) {
      await button('Trang sau').click();
    } else break;
  }
  await button('Xem lịch', schedule).click();
  const approval = page.getByRole('dialog', { name: 'Chi tiết lịch chờ duyệt' });
  await button('Phê duyệt lịch', approval).click();
  await page.getByRole('status').filter({ hasText: 'Đã phê duyệt lịch.' }).waitFor();
  await noOverflow();
  await logout();

  await signIn(employee, password);
  await button('Mở dự án').click();
  await page.getByRole('button', { name: /^Bước 1 :/ }).click();
  const citizens = page.getByRole('region', { name: 'Người dân và thửa đất' });
  await button('Đồng ý', citizens).click();
  await citizens.locator('.badge').filter({ hasText: /^Đồng ý$/ }).waitFor();
  assert.deepEqual(errors, []);
  console.log('PASS React browser: three roles, keyboard and history navigation, reports, responsive view, project, schedule approval, Office review and result update');
} finally {
  await browser.close();
}
