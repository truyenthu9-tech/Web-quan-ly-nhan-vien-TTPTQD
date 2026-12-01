import React, { useReducer, useState } from 'react';
import { api } from '../api/client.js';
import { ActionForm, Box, Dialog, Feedback, Field, List, Loading, ScheduleBadge, Table, Title, dateTime,
  useDetail, useProjectNames } from '../components/ui.jsx';
import { Icon } from '../components/icons.jsx';

const stepLabel = number => 'Bước ' + String(number).padStart(2, '0');
const vietnamInput = value => value ? new Date(Date.parse(value) + 7 * 3600000).toISOString().slice(0, 16) : '';

export function ScheduleEditor({ projectId }) {
  const [revision, reload] = useReducer(value => value + 1, 0);
  const [replacement, setReplacement] = useState(false);
  const path = '/projects/' + projectId + '/schedule-draft';
  const { data, error } = useDetail(path, revision);
  if (!data && !error) return <Loading>Đang tải lịch…</Loading>;
  if (error && error.status !== 404) return <Feedback retry={reload}>{error.message}</Feedback>;
  const editing = !data || replacement || ['DRAFT', 'REJECTED'].includes(data.status);
  const canSubmit = data?.status === 'DRAFT' && !replacement;

  return <Box title="Lịch trình chung của dự án" icon="calendar" actions={data && <div className="inline">
    <span className="muted">Phiên bản {data.revision}</span><ScheduleBadge status={data.status} />
  </div>}>
    {data?.rejectionReason && data.status === 'REJECTED' && <p className="feedback error">Lý do từ chối · {data.rejectionReason}</p>}
    {editing ? <ActionForm key={data?.version + '-' + replacement} label="Lưu lịch nháp" icon="check" run={async values => {
      const steps = Array.from({ length: 12 }, (_, index) => ({
        stepNo: index + 1, startsAt: values['s' + index] + ':00+07:00', endsAt: values['e' + index] + ':00+07:00',
      }));
      if (steps.some(step => step.startsAt > step.endsAt)) throw new Error('Ngày kết thúc phải từ ngày bắt đầu trở đi.');
      await api(path, { method: 'PUT', body: {
        scheduleId: replacement ? undefined : data?.scheduleId, version: replacement ? undefined : data?.version, steps,
      } });
      setReplacement(false);
      reload();
    }}>
      <p className="muted">Điền thời gian bắt đầu và kết thúc cho đủ 12 bước theo giờ Việt Nam (UTC+7).</p>
      {Array.from({ length: 12 }, (_, index) => <div className="schedule-row" key={index}>
        <strong>{stepLabel(index + 1)}</strong>
        <Field label="Bắt đầu" name={'s' + index} type="datetime-local" defaultValue={vietnamInput(data?.steps[index]?.startsAt)} required />
        <Field label="Kết thúc" name={'e' + index} type="datetime-local" defaultValue={vietnamInput(data?.steps[index]?.endsAt)} required />
      </div>)}
    </ActionForm> : <ScheduleTable steps={data.steps} />}
    {canSubmit && <ActionForm label="Gửi Giám đốc duyệt" icon="arrow" run={async () => {
      await api('/schedules/' + data.scheduleId + '/submit', { method: 'POST', body: { version: data.version } });
      reload();
    }} />}
    {data?.status === 'APPROVED' && !replacement && <div><button type="button" onClick={() => setReplacement(true)}>
      <Icon name="calendar" size={18} />Yêu cầu thay đổi lịch</button></div>}
    {replacement && <div><button type="button" onClick={() => setReplacement(false)}>Hủy thay đổi</button></div>}
  </Box>;
}

function ScheduleTable({ steps }) {
  return <Table label="Thời gian của 12 bước" head={['Bước', 'Bắt đầu', 'Kết thúc']}
    rows={steps.map(step => [step.stepNo, <strong>{stepLabel(step.stepNo)}</strong>, dateTime(step.startsAt), dateTime(step.endsAt)])} />;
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
