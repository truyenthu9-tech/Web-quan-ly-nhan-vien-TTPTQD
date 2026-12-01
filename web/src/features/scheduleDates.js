export const stepLabel = number => 'Bước ' + String(number).padStart(2, '0');

export function vietnamDate(value) {
  return value ? new Date(Date.parse(value) + 7 * 3600000).toISOString().slice(0, 10) : '';
}

export function isoToDmy2(isoStr) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(isoStr)) return '';
  const [y, m, d] = isoStr.split('-');
  return `${d}/${m}/${y.slice(-2)}`;
}

export function parseDmy2(text) {
  const value = String(text ?? '').trim();
  const match = value.match(/^(\d{2})\/(\d{2})\/(\d{2})$/);
  if (!match) return null;
  const day = Number(match[1]);
  const month = Number(match[2]);
  const year = 2000 + Number(match[3]);
  if (month < 1 || month > 12 || day < 1 || day > 31) return null;
  const check = new Date(Date.UTC(year, month - 1, day));
  if (check.getUTCFullYear() !== year || check.getUTCMonth() !== month - 1 || check.getUTCDate() !== day) {
    return null;
  }
  return check.toISOString().slice(0, 10);
}

export function addDaysIso(dateStr, days) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(dateStr) || !Number.isInteger(days) || days < 0) return '';
  const [y, m, d] = dateStr.split('-').map(Number);
  return new Date(Date.UTC(y, m - 1, d + days)).toISOString().slice(0, 10);
}

export function diffDaysIso(startStr, endStr) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(startStr) || !/^\d{4}-\d{2}-\d{2}$/.test(endStr)) return '';
  const [sy, sm, sd] = startStr.split('-').map(Number);
  const [ey, em, ed] = endStr.split('-').map(Number);
  const diff = Math.round((Date.UTC(ey, em - 1, ed) - Date.UTC(sy, sm - 1, sd)) / 86400000);
  return diff >= 0 ? String(diff) : '';
}

export function parseDurationDays(text) {
  const raw = String(text ?? '').trim();
  if (!/^\d+$/.test(raw)) return null;
  const value = Number(raw);
  return Number.isInteger(value) && value >= 0 ? value : null;
}

export function applyRowEdit(row, patch) {
  const next = { ...row, ...patch };
  if ('startText' in patch) {
    const startIso = parseDmy2(next.startText);
    const days = parseDurationDays(next.durationDays);
    const endIso = parseDmy2(next.endText);
    if (startIso && days !== null) {
      next.endText = isoToDmy2(addDaysIso(startIso, days));
    } else if (startIso && endIso && endIso >= startIso) {
      next.durationDays = diffDaysIso(startIso, endIso);
    }
  } else if ('durationDays' in patch) {
    const startIso = parseDmy2(next.startText);
    const days = parseDurationDays(next.durationDays);
    if (startIso && days !== null) {
      next.endText = isoToDmy2(addDaysIso(startIso, days));
    }
  } else if ('endText' in patch) {
    const startIso = parseDmy2(next.startText);
    const endIso = parseDmy2(next.endText);
    if (startIso && endIso) {
      next.durationDays = endIso >= startIso ? diffDaysIso(startIso, endIso) : '';
    }
  }
  return next;
}

export function evaluateScheduleRows(rows) {
  return rows.reduce((acc, row, index) => {
    const prevEndIso = index > 0 ? acc[index - 1].endIso : '';
    const startRaw = String(row.startText ?? '').trim();
    const endRaw = String(row.endText ?? '').trim();
    const durationRaw = String(row.durationDays ?? '').trim();

    const startIso = parseDmy2(startRaw);
    const endIso = parseDmy2(endRaw);
    const duration = parseDurationDays(durationRaw);

    let startError = '';
    if (startRaw && !startIso) {
      startError = 'Nhập đúng định dạng dd/mm/yy.';
    } else if (startIso && prevEndIso && startIso < prevEndIso) {
      startError = `Không được nhỏ hơn ngày kết thúc ${stepLabel(index)} (${isoToDmy2(prevEndIso)}).`;
    }

    const durationError = durationRaw !== '' && duration === null ? 'Nhập số ngày nguyên >= 0.' : '';

    let endError = '';
    if (endRaw && !endIso) {
      endError = 'Nhập đúng định dạng dd/mm/yy.';
    } else if (startIso && endIso && endIso < startIso) {
      endError = 'Không được nhỏ hơn ngày bắt đầu.';
    }

    acc.push({
      startIso: startIso ?? '',
      endIso: endIso ?? '',
      minStartIso: prevEndIso || '',
      minEndIso: startIso || prevEndIso || '',
      startError,
      durationError,
      endError,
    });
    return acc;
  }, []);
}

export function buildValidatedSteps(rows) {
  const evaluated = evaluateScheduleRows(rows);
  const steps = [];
  for (let index = 0; index < 12; index++) {
    const row = rows[index];
    const info = evaluated[index];
    const stepName = stepLabel(index + 1);
    if (!String(row.startText ?? '').trim()) {
      throw new Error(`Vui lòng nhập ngày bắt đầu cho ${stepName} theo định dạng dd/mm/yy.`);
    }
    if (!info.startIso) {
      throw new Error(`Ngày bắt đầu của ${stepName} phải đúng định dạng dd/mm/yy (ví dụ 30/11/26).`);
    }
    if (index > 0) {
      const prevEndIso = evaluated[index - 1].endIso;
      if (prevEndIso && info.startIso < prevEndIso) {
        throw new Error(`Ngày bắt đầu của ${stepName} không được nhỏ hơn ngày kết thúc của ${stepLabel(index)} (${isoToDmy2(prevEndIso)}).`);
      }
    }
    if (!String(row.endText ?? '').trim()) {
      throw new Error(`Vui lòng nhập ngày kết thúc hoặc số ngày hoàn thành cho ${stepName}.`);
    }
    if (!info.endIso) {
      throw new Error(`Ngày kết thúc của ${stepName} phải đúng định dạng dd/mm/yy (ví dụ 07/12/26).`);
    }
    if (info.endIso < info.startIso) {
      throw new Error(`Ngày kết thúc của ${stepName} không được nhỏ hơn ngày bắt đầu.`);
    }
    steps.push({
      stepNo: index + 1,
      startsAt: info.startIso + 'T00:00:00+07:00',
      endsAt: info.endIso + 'T23:59:59+07:00',
    });
  }
  return steps;
}
