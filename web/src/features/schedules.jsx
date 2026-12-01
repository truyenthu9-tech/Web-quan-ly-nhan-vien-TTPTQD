import React, { useId, useReducer, useRef, useState } from 'react';
import { api } from '../api/client.js';
import { ActionForm, Box, Dialog, Feedback, Field, List, Loading, ScheduleBadge, Table, Title, dateOnly, dateTime,
  useDetail, useProjectNames } from '../components/ui.jsx';
import { Icon } from '../components/icons.jsx';
import { applyRowEdit, buildValidatedSteps, diffDaysIso, evaluateScheduleRows, isoToDmy2, parseDmy2,
  stepLabel, vietnamDate } from './scheduleDates.js';

function initialDraftRows(steps) {
  return Array.from({ length: 12 }, (_, index) => {
    const step = steps?.[index];
    const startIso = vietnamDate(step?.startsAt);
    const endIso = vietnamDate(step?.endsAt);
    return {
      startText: isoToDmy2(startIso),
      durationDays: startIso && endIso ? diffDaysIso(startIso, endIso) : '',
      endText: isoToDmy2(endIso),
    };
  });
}

function DateDmyField({ label, name, value, minIso, error, required, onChangeText }) {
  const id = useId();
  const pickerRef = useRef(null);
  const isoValue = parseDmy2(value) ?? '';
  return <div className="field">
    <label htmlFor={id}><span>{label}</span>{required && <span className="required" aria-hidden="true"> *</span>}</label>
    <div className="date-dmy-wrap">
      <input id={id} name={name} type="text" inputMode="numeric" placeholder="dd/mm/yy" maxLength={8}
        value={value} aria-invalid={error ? 'true' : undefined}
        onChange={event => onChangeText(event.target.value)} required={required} />
      <input ref={pickerRef} type="date" tabIndex={-1} aria-hidden="true" className="date-dmy-native"
        min={minIso || undefined} value={isoValue}
        onChange={event => { if (event.target.value) onChangeText(isoToDmy2(event.target.value)); }} />
      <button type="button" className="icon-button date-dmy-btn" aria-label={'Chọn lịch · ' + label}
        onClick={() => {
          const el = pickerRef.current;
          if (!el) return;
          if (typeof el.showPicker === 'function') el.showPicker();
          else el.click();
        }}>
        <Icon name="calendar" size={18} />
      </button>
    </div>
    {error && <small className="field-error" role="alert">{error}</small>}
  </div>;
}

function ScheduleDraftForm({ initialSteps, scheduleId, version, replacement, path, onSaved }) {
  const [rows, setRows] = useState(() => initialDraftRows(initialSteps));
  const computed = evaluateScheduleRows(rows);

  function updateRow(index, patch) {
    setRows(currentRows => currentRows.map((item, i) => i === index ? applyRowEdit(item, patch) : item));
  }

  return <ActionForm label="Lưu lịch nháp" icon="check" run={async () => {
    const steps = buildValidatedSteps(rows);
    await api(path, { method: 'PUT', body: {
      scheduleId: replacement ? undefined : scheduleId,
      version: replacement ? undefined : version,
      steps,
    } });
    onSaved();
  }}>
    <p className="muted">Nhập hoặc chọn Ngày bắt đầu và Ngày kết thúc theo định dạng dd/mm/yy (cho phép chọn ngày nhỏ hơn hôm nay); nhập Số ngày hoàn thành để tự động tính ngày kết thúc.</p>
    {rows.map((row, index) => {
      const info = computed[index];
      return <div className="schedule-row" key={index}>
        <strong>{stepLabel(index + 1)}</strong>
        <DateDmyField label="Ngày bắt đầu" name={'s' + index} minIso={info.minStartIso}
          value={row.startText} error={info.startError || undefined}
          onChangeText={startText => updateRow(index, { startText })} required />
        <Field label="Thời gian hoàn thành (ngày)" name={'d' + index} type="number" min={0} step={1}
          placeholder="Nhập số ngày" value={row.durationDays} error={info.durationError || undefined}
          onChange={event => updateRow(index, { durationDays: event.target.value })} />
        <DateDmyField label="Ngày kết thúc" name={'e' + index} minIso={info.minEndIso}
          value={row.endText} error={info.endError || undefined}
          onChangeText={endText => updateRow(index, { endText })} required />
      </div>;
    })}
  </ActionForm>;
}

export function ScheduleEditor({ projectId }) {
  const [revision, reload] = useReducer(value => value + 1, 0);
  const [replacement, setReplacement] = useState(false);
  const [editingSchedule, setEditingSchedule] = useState(false);
  const path = '/projects/' + projectId + '/schedule-draft';
  const { data, error } = useDetail(path, revision);
  if (!data && !error) return <Loading>Đang tải lịch…</Loading>;
  if (error && error.status !== 404) return <Feedback retry={reload}>{error.message}</Feedback>;
  const editing = !data || replacement || editingSchedule;
  const canEdit = Boolean(data) && ['DRAFT', 'SUBMITTED', 'REJECTED'].includes(data.status) && !editing;
  const canSubmit = data?.status === 'DRAFT' && !editing;
  const canCancelApproval = data?.status === 'SUBMITTED' && !editing;

  return <Box title="Lịch trình chung của dự án" icon="calendar" actions={data && <div className="inline">
    <span className="muted">Phiên bản {data.revision}</span>{data.status !== 'DRAFT' && <ScheduleBadge status={data.status} />}
  </div>}>
    {data?.rejectionReason && data.status === 'REJECTED' && <p className="feedback error">Lý do từ chối · {data.rejectionReason}</p>}
    {editing ? <ScheduleDraftForm
      key={(data?.scheduleId ?? 'new') + '-' + (data?.version ?? 0) + '-' + replacement + '-' + editingSchedule}
      initialSteps={data?.steps}
      scheduleId={data?.scheduleId}
      version={data?.version}
      replacement={replacement}
      path={path}
      onSaved={() => { setReplacement(false); setEditingSchedule(false); reload(); }}
    /> : <ScheduleTable steps={data.steps} />}
    {(canSubmit || canCancelApproval || canEdit || (data?.status === 'APPROVED' && !replacement)) && <div className="inline">
      {canSubmit && <ActionForm label="Gửi Giám đốc duyệt" icon="arrow" run={async () => {
        await api('/schedules/' + data.scheduleId + '/submit', { method: 'POST', body: { version: data.version } });
        reload();
      }} />}
      {canCancelApproval && <ActionForm label="Hủy phê duyệt" variant="secondary" icon="back" run={async () => {
        await api('/schedules/' + data.scheduleId + '/cancel', { method: 'POST', body: { version: data.version } });
        setEditingSchedule(false);
        reload();
      }} />}
      {canEdit && <button type="button" onClick={() => setEditingSchedule(true)}>
        <Icon name="file" size={18} />Sửa
      </button>}
      {data?.status === 'APPROVED' && !replacement && <button type="button" onClick={() => setReplacement(true)}>
        <Icon name="calendar" size={18} />Yêu cầu thay đổi lịch</button>}
    </div>}
    {editingSchedule && <div><button type="button" onClick={() => setEditingSchedule(false)}>Hủy</button></div>}
    {replacement && <div><button type="button" onClick={() => setReplacement(false)}>Hủy thay đổi</button></div>}
  </Box>;
}

function ScheduleTable({ steps }) {
  return <Table label="Thời gian của 12 bước" head={['Bước', 'Bắt đầu', 'Kết thúc']}
    rows={steps.map(step => [
      step.stepNo,
      <strong>{stepLabel(step.stepNo)}</strong>,
      isoToDmy2(vietnamDate(step.startsAt)) || dateOnly(step.startsAt),
      isoToDmy2(vietnamDate(step.endsAt)) || dateOnly(step.endsAt),
    ])} />;
}

export default function ScheduleQueue() {
  const [selected, setSelected] = useState(null);
  const [message, setMessage] = useState('');
  const [revision, reload] = useReducer(value => value + 1, 0);
  const detail = useDetail(selected && '/schedules/' + selected, revision);
  const names = useProjectNames();
  async function decide(action, body) {
    try {
      await api('/schedules/' + selected + '/' + action, { method: 'POST', body: { version: detail.data.version, ...body } });
    } catch (error) {
      if (error.status !== 409) throw error;
      setMessage('Lịch đã thay đổi. Danh sách chờ duyệt đã được cập nhật.');
      setSelected(null);
      reload();
      return;
    }
    setMessage(action === 'approve' ? 'Đã phê duyệt lịch.' : 'Đã từ chối lịch và lưu lý do.');
    setSelected(null);
    reload();
  }
  return <>
    <Title title="Lịch chờ duyệt" description="Kiểm tra các mốc thời gian trước khi phê duyệt hoặc trả lại cho nhân viên." />
    <div className="page-stack">
      {message && <Feedback tone="success">{message}</Feedback>}
      <Box title="Danh sách đề nghị duyệt" icon="calendar">
        <List path="/schedules?status=SUBMITTED" refresh={revision} empty="Hiện không có lịch nào đang chờ duyệt.">
          {items => <Table label="Lịch đang chờ duyệt" head={['Dự án', 'Phiên bản', 'Gửi lúc', '']} rows={items.map(entry => [
            entry.scheduleId, <strong>{entry.projectName || names[entry.projectId] || entry.projectId}</strong>, entry.revision, dateTime(entry.submittedAt),
            <button type="button" className="text-button" onClick={() => setSelected(entry.scheduleId)}>Xem lịch <Icon name="chevron" size={16} /></button>,
          ])} />}
        </List>
      </Box>
    </div>
    {selected && <Dialog title="Chi tiết lịch chờ duyệt" onClose={() => setSelected(null)}>
      {detail.error ? <Feedback retry={reload}>{detail.error.message}</Feedback> : !detail.data ? <Loading /> : <>
        <ScheduleTable steps={detail.data.steps} />
        {detail.data.status === 'SUBMITTED' ? <><ActionForm label="Phê duyệt lịch" icon="check" run={() => decide('approve')} />
        <div className="form-divider"><ActionForm label="Từ chối lịch" variant="danger-button" run={body => decide('reject', body)}>
          <Field label="Lý do từ chối" name="reason" required />
        </ActionForm></div></> : <Feedback>Lịch này đã được xử lý.</Feedback>}
      </>}
    </Dialog>}
  </>;
}
