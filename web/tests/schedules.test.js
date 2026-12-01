import test from 'node:test';
import assert from 'node:assert/strict';
import { addDaysIso, applyRowEdit, buildValidatedSteps, diffDaysIso, evaluateScheduleRows, isoToDmy2, parseDmy2 } from '../src/features/scheduleDates.js';

function makeValidRows(startIso = '2025-01-15', days = 2) {
  const rows = [];
  let cursor = startIso;
  for (let i = 0; i < 12; i++) {
    const endIso = addDaysIso(cursor, days);
    rows.push({
      startText: isoToDmy2(cursor),
      durationDays: String(days),
      endText: isoToDmy2(endIso),
    });
    cursor = endIso;
  }
  return rows;
}

test('parseDmy2 and isoToDmy2 strictly enforce dd/mm/yy calendar dates', () => {
  assert.equal(parseDmy2('30/11/26'), '2026-11-30');
  assert.equal(isoToDmy2('2027-01-04'), '04/01/27');
  assert.equal(parseDmy2('2026-11-30'), null);
  assert.equal(parseDmy2('30/11/2026'), null);
  assert.equal(parseDmy2('31/02/26'), null);
});

test('allows past dates earlier than today and syncs start, duration, and end bidirectionally', () => {
  const rows = makeValidRows('2025-01-15', 3);
  const res = evaluateScheduleRows(rows);
  assert.equal(res.every(item => !item.startError && !item.durationError && !item.endError), true);

  const built = buildValidatedSteps(rows);
  assert.equal(built.length, 12);
  assert.equal(built[0].startsAt, '2025-01-15T00:00:00+07:00');
  assert.equal(built[0].endsAt, '2025-01-18T23:59:59+07:00');

  const editedEnd = applyRowEdit(rows[0], { endText: '20/01/25' });
  assert.equal(editedEnd.durationDays, '5');
  assert.equal(diffDaysIso('2025-01-15', '2025-01-20'), '5');

  const editedDuration = applyRowEdit(editedEnd, { durationDays: '10' });
  assert.equal(editedDuration.endText, '25/01/25');
});

test('rejects bad dd/mm/yy format, end before start, and step start before previous step end', () => {
  const badFormat = makeValidRows('2026-11-30', 2);
  badFormat[0].startText = '2026-11-30';
  assert.throws(() => buildValidatedSteps(badFormat), /dd\/mm\/yy/);

  const endBeforeStart = makeValidRows('2026-11-30', 2);
  endBeforeStart[0] = applyRowEdit(endBeforeStart[0], { endText: '28/11/26' });
  assert.throws(() => buildValidatedSteps(endBeforeStart), /không được nhỏ hơn ngày bắt đầu/);

  const overlap = makeValidRows('2026-11-30', 3);
  overlap[1] = applyRowEdit(overlap[1], { startText: '02/12/26' });
  assert.throws(() => buildValidatedSteps(overlap), /ngày kết thúc của Bước 01/);
});
