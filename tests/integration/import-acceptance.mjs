import assert from 'node:assert/strict';
import { once } from 'node:events';
import { readdir } from 'node:fs/promises';
import { createServer } from 'node:http';
import { Readable } from 'node:stream';
import proxy from '../../web/api/proxy.js';
import { spreadsheet } from '../fixtures/office.mjs';
import { csv, csvHeaders, sampleRow, fileForm, origin, directorLogin, employee,
  createProject, joinProject, request, tag, waitForBatch } from '../fixtures/acceptance.mjs';

const director = await directorLogin();
const owner = await employee(director, 'owner');
const other = await employee(director, 'other');
const { projectId, identityKey } = await createProject(owner, 'Kiểm thử nhập ' + tag);
const project = '/projects/' + projectId;
const imports = project + '/imports';
const first = sampleRow(tag + '-01', 'Hộ kiểm thử 01', '01');
const second = sampleRow(tag + '-02', 'Hộ kiểm thử 02', '02');
const options = (auth, method, body, expected, base) => ({ auth, method, body, expected, base });
const upload = (name, bytes, expected = 202, base) =>
  request(imports, options(owner, 'POST', fileForm(name, bytes), expected, base));
const inspect = (name, bytes, expected = 200, base) =>
  request(imports + '/inspect', options(owner, 'POST', fileForm(name, bytes), expected, base));

process.env.BACKEND_URL = origin;
process.env.PROXY_MAX_REQUEST_BYTES = String(20 * 1024);
const server = createServer((req, res) => {
  const incoming = new URL(req.url, 'http://localhost');
  const query = new URLSearchParams({ path: incoming.pathname.slice('/api/v1/'.length) });
  for (const [name, value] of incoming.searchParams) query.append(name, value);
  req.url = '/api/proxy?' + query;
  res.status = code => { res.statusCode = code; return res; };
  res.json = value => {
    res.setHeader('content-type', 'application/json');
    res.end(JSON.stringify(value));
  };
  res.send = value => res.end(value);
  void proxy(req, res);
}).listen(0, '127.0.0.1');
await once(server, 'listening');
const proxyOrigin = 'http://127.0.0.1:' + server.address().port;

try {
  await request(imports, options(other, 'GET', undefined, 404));
  await request(imports + '/inspect', options(other, 'POST', fileForm('fixture.csv', csv([first])), 404));
  await request(imports, options(other, 'POST', fileForm('fixture.csv', csv([first])), 404));
  await joinProject(other, { projectId, identityKey });
  const { batchId } = await upload('identity-fixture.csv', csv([first, second]));
  const batch = '/imports/' + batchId;
  const review = await waitForBatch(owner, batch, 'REVIEW');
  const rows = await request(batch + '/rows', { auth: owner });
  assert.equal(rows.total, 2);
  const [one, two] = rows.items;
  const row = batch + '/rows/' + two.rowId;
  const denied = [
    [batch, 'GET'], [batch + '/rows', 'GET'],
    [row, 'PATCH', { revision: review.revision, draftData: { identityKey: tag } }],
    [batch + '/validate', 'POST', { revision: review.revision }],
    [batch + '/confirm', 'POST', { revision: review.revision, confirmedRowIds: [two.rowId] }],
  ];
  for (const base of [origin, proxyOrigin]) {
    for (const [path, method, body] of denied) {
      const result = await request(path, options(other, method, body, 404, base));
      for (const value of [batchId, first[1], second[1]]) assert.ok(!JSON.stringify(result).includes(value));
    }
    await request(batch, options(director, 'GET', undefined, 403, base));
    assert.equal((await request(imports, options(other, 'GET', undefined, 200, base))).total, 0);
    const page = await request(batch + '/rows?page=1&size=1', options(owner, 'GET', undefined, 200, base));
    assert.deepEqual(page.items.map(item => item.rowId), [two.rowId]);
  }
  console.log('PASS B3 scope: owner and second project member, view/edit/validate/confirm, Gateway and proxy');

  const edit = (identityKey, revision, expected = 200, path = row) =>
    request(path, options(owner, 'PATCH', { revision, draftData: { identityKey } }, expected));
  const validate = revision => request(batch + '/validate', options(owner, 'POST', { revision }, 200));
  const confirm = (revision, rowIds, expected = 202) =>
    request(batch + '/confirm', options(owner, 'POST', { revision, confirmedRowIds: rowIds }, expected));
  await edit('x'.repeat(201), review.revision, 422);
  const conflict = await edit(' ' + first[0] + ' ', review.revision);
  assert.equal(conflict.draftData.identityKey, first[0]);
  await edit(tag, review.revision, 409);
  const invalid = await validate(conflict.revision);
  assert.deepEqual(new Set(invalid.issues.filter(issue => issue.code === 'IDENTITY_CONFLICT').map(issue => issue.rowId)),
    new Set([one.rowId, two.rowId]));
  assert.deepEqual(invalid.validRows, []);
  await confirm(conflict.revision, [two.rowId], 422);
  assert.equal((await request(project + '/citizens', { auth: owner })).total, 0);
  const correctedCode = tag + '-CORRECTED';
  const corrected = await edit('  ' + correctedCode + '  ', conflict.revision);
  const saved = (await request(batch + '/rows', { auth: owner })).items[1];
  assert.equal(saved.draftData.identityKey, correctedCode);
  assert.deepEqual(saved.rawData, two.rawData);
  assert.deepEqual(saved.sourceLocator, two.sourceLocator);
  assert.deepEqual((await validate(corrected.revision)).issues, []);
  await confirm(corrected.revision, [two.rowId]);
  const partial = await waitForBatch(owner, batch, 'REVIEW', corrected.revision + 1);
  await edit(tag, partial.revision, 404);
  const committed = await request(project + '/citizens', { auth: owner });
  assert.deepEqual(committed.items.map(item => [item.identityKey, item.fullName]), [[correctedCode, second[1]]]);
  const reused = await edit(correctedCode, partial.revision, 200, batch + '/rows/' + one.rowId);
  assert.equal((await validate(reused.revision)).issues[0].code, 'IDENTITY_CONFLICT');
  await confirm(reused.revision, [one.rowId], 422);
  assert.deepEqual((await request(project + '/citizens', { auth: owner })).items, committed.items);
  console.log('PASS B2 API: trim, 422, 409, detect both conflicting drafts, reject partial conflict, preserve source, confirm corrected identity, block confirmed row');

  // Run on an isolated fixture with DRS_MAX_FILE_SIZE=16KB, DRS_MAX_REQUEST_SIZE=18KB
  // and DRS_OFFICE_MAX_EXPANDED_SIZE=6KB.
  const goodOffice = spreadsheet([csvHeaders, first]);
  const bigOffice = spreadsheet([csvHeaders, ...Array.from({ length: 18 }, (_, i) =>
    sampleRow(tag + '-x' + i, 'Hộ giả trong sổ ' + i, String(i + 10)))]);
  assert.ok(bigOffice.length < 16 * 1024);
  const paddedRow = sampleRow(tag + '-LIMIT', 'Hộ ở ngưỡng', '80');
  const padding = 16 * 1024 - csv([paddedRow]).length;
  for (const index of [2, 3, 4]) paddedRow[index] += ' '.repeat(Math.floor(padding / 4));
  paddedRow[6] += ' '.repeat(padding - 3 * Math.floor(padding / 4));
  const atLimit = csv([paddedRow]);
  assert.equal(atLimit.length, 16 * 1024);
  const tooLargeCsv = Buffer.concat([atLimit, Buffer.from(' ')]);
  const before = (await request(imports, { auth: owner })).total;
  const importDir = process.env.PTQD_TEST_IMPORT_DIR;
  const tmpDir = process.env.PTQD_TEST_UPLOAD_TMP;
  const storedBefore = importDir && (await readdir(importDir)).sort();
  await inspect('small.xlsx', goodOffice);
  for (const base of [origin, proxyOrigin]) {
    await inspect('limit.csv', atLimit, 200, base);
    for (const path of [imports, imports + '/inspect']) {
      const envelope = fileForm('limit.csv', atLimit);
      envelope.set('options', '{}' + ' '.repeat(3 * 1024));
      await request(path, options(owner, 'POST', envelope, 413, base));
    }
    await inspect('oversize.csv', tooLargeCsv, 413, base);
    await upload('oversize.csv', tooLargeCsv, 413, base);
    const expandedInspect = await inspect('expanded.xlsx', bigOffice, 413, base);
    const expandedUpload = await upload('expanded.xlsx', bigOffice, 413, base);
    for (const error of [expandedInspect, expandedUpload]) assert.match(error.message, /giải nén/);
    await upload('invalid.bin', Buffer.from('fixture'), 415, base);
  }
  assert.equal((await request(imports, { auth: owner })).total, before);
  assert.equal((await request(project + '/citizens', { auth: owner })).total, 1);
  if (importDir) assert.deepEqual((await readdir(importDir)).sort(), storedBefore);
  if (tmpDir) assert.deepEqual((await readdir(tmpDir)).filter(name => name.startsWith('ptqd-inspect-')), []);
  const accepted = await upload('limit.csv', atLimit, 202, proxyOrigin);
  await waitForBatch(owner, '/imports/' + accepted.batchId, 'REVIEW');
  await upload('proxy-too-large.csv', Buffer.alloc(21 * 1024, 32), 413, proxyOrigin);
  const streamed = await fetch(proxyOrigin + '/api/v1' + imports, {
    method: 'POST', headers: { Authorization: 'Bearer ' + owner.accessToken, 'Content-Type': 'application/octet-stream' },
    body: Readable.toWeb(Readable.from([Buffer.alloc(12 * 1024), Buffer.alloc(9 * 1024)])), duplex: 'half',
  });
  assert.equal(streamed.status, 413);
  assert.match((await streamed.json()).message, /yêu cầu vượt giới hạn/);
  console.log('PASS B3 sizes: valid multipart at file limit, upload/inspect 413 and 415, actual expanded bytes, rollback and file cleanup, proxy streamed 413');
} finally {
  server.closeAllConnections();
  server.close();
}
