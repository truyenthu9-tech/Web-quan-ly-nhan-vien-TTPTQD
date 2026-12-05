import React, { useRef, useState } from 'react';
import { api, params } from '../api/client.js';
import { ActionForm, Badge, Box, Dialog, Empty, Feedback, Field, List, Loading, Meter, Segments, Table, Title,
  amount, dateTime, useDetail, useEmployeeNames } from '../components/ui.jsx';
import { Icon } from '../components/icons.jsx';

const formulaLabels = { MEAN_12: 'Trung bình 12 bước', COMPLETED_STEPS: 'Tỷ lệ số bước hoàn thành' };
const stepLabel = number => 'Bước ' + String(number).padStart(2, '0');

export function Notices({ user, navigate }) {
  const director = user?.role === 'DIRECTOR';
  const noticeListRef = useRef(null);
  const [report, setReport] = useState(null);
  const [rejectedNotice, setRejectedNotice] = useState(null);
  const [acknowledging, setAcknowledging] = useState(false);
  const [markError, setMarkError] = useState(null);
  const [unread, setUnread] = useState(false);
  const detail = useDetail(report && '/reports/weekly/' + report);

  function applyReadLocally(noticeId, readAt = new Date().toISOString()) {
    if (unread) {
      noticeListRef.current?.reload();
    } else {
      noticeListRef.current?.updateItems(items => items.map(n => n.id === noticeId ? { ...n, readAt } : n));
    }
  }

  async function markRead(item) {
    if (item.readAt) return;
    await api('/notifications/' + item.id + '/read', { method: 'PATCH', body: { read: true } });
    applyReadLocally(item.id);
    window.dispatchEvent(new Event('ptqd:notifications-changed'));
  }

  async function openApprovedSchedule(item) {
    setMarkError(null);
    try {
      await markRead(item);
      navigate?.('projects', { projectId: item.payload.projectId, tab: 'schedule' });
    } catch (error) {
      setMarkError(error.message);
    }
  }

  async function acknowledgeRejected() {
    if (!rejectedNotice || acknowledging) return;
    setAcknowledging(true);
    setMarkError(null);
    try {
      await markRead(rejectedNotice);
      setRejectedNotice(null);
    } catch (error) {
      setMarkError(error.message);
    } finally {
      setAcknowledging(false);
    }
  }

  return <>
    <Title title={director ? 'Thông báo và báo cáo' : 'Thông báo'}
      description={director ? 'Theo dõi cảnh báo tiến độ và tra cứu các kỳ báo cáo đã chốt.' : 'Thông báo kết quả phê duyệt hoặc từ chối lịch trình chung của dự án.'} />
    <div className="page-stack">
      <Box title="Thông báo nội bộ" icon="bell" actions={<label className="check-control">
        <input type="checkbox" checked={unread} onChange={event => setUnread(event.target.checked)} /> Chỉ hiện mục chưa đọc
      </label>}>
        {markError && !rejectedNotice && <Feedback>{markError}</Feedback>}
        <List listRef={noticeListRef} path={'/notifications' + params({ unread })} empty={unread ? 'Bạn đã đọc hết thông báo.' : 'Chưa có thông báo nào.'}>
          {items => <div className="notice-list">{items.map(item => {
            const weekly = item.type === 'WEEKLY';
            const approved = item.type === 'SCHEDULE_APPROVED';
            const rejected = item.type === 'SCHEDULE_REJECTED';
            const handleSelect = approved ? () => openApprovedSchedule(item) : rejected ? () => { setMarkError(null); setRejectedNotice(item); } : undefined;
            const icon = weekly ? 'file' : approved ? 'check' : 'alert';
            return <article key={item.id} className={'notice-row' + (handleSelect ? ' notice-row--clickable' : '')} data-unread={!item.readAt}
              onClick={handleSelect ? event => { if (!event.target.closest('button,form,a')) handleSelect(); } : undefined}>
              <span className="section-icon"><Icon name={icon} size={18} /></span>
              <div>
                <h3>{weekly ? 'Báo cáo tuần ' + item.payload.periodKey
                  : approved ? 'Thông báo lịch trình của bạn đã được phê duyệt'
                  : rejected ? 'Lịch trình của bạn đã bị từ chối'
                  : 'Cảnh báo quá hạn'}</h3>
                {weekly ? <button type="button" className="text-button" onClick={() => setReport(item.payload.reportId)}>Xem báo cáo</button>
                  : (approved || rejected) ? <>
                    <p>{item.payload.projectName || item.payload.projectId}{item.payload.projectCode ? ' (Mã dự án: ' + item.payload.projectCode + ')' : ''} · Phiên bản {item.payload.revision ?? '—'}</p>
                    <button type="button" className="text-button row-link" onClick={handleSelect}>
                      {approved ? <>Chuyển đến trang lịch trình <Icon name="arrow" size={16} /></> : <>Xem lý do bị từ chối <Icon name="chevron" size={16} /></>}
                    </button>
                  </>
                  : <p>{item.payload.projectName || item.payload.projectId} · {stepLabel(item.payload.stepNo)} · {item.payload.green}/{item.payload.total} hồ sơ hoàn thành</p>}
                <div className="inline"><small>{dateTime(item.createdAt)}</small><Badge tone={item.readAt ? 'neutral' : 'info'}>{item.readAt ? 'Đã đọc' : 'Chưa đọc'}</Badge></div>
              </div>
              {!item.readAt && <ActionForm label="Đánh dấu đã đọc" variant="secondary" run={async () => {
                await api('/notifications/' + item.id + '/read', { method: 'PATCH', body: { read: true } });
                applyReadLocally(item.id);
                window.dispatchEvent(new Event('ptqd:notifications-changed'));
                return false;
              }} />}
            </article>;
          })}</div>}
        </List>
      </Box>
      {director && <Box title="Lịch sử báo cáo tuần" icon="file">
        <List path="/reports/weekly" empty="Chưa có báo cáo tuần trong phạm vi của bạn.">
          {items => <Table label="Lịch sử báo cáo tuần" head={['Kỳ báo cáo', 'Thời điểm chốt', '']} rows={items.map(item => [
            item.id, <strong>{item.periodKey}</strong>, dateTime(item.cutoffAt),
            <button type="button" className="text-button" onClick={() => setReport(item.id)}>Mở báo cáo <Icon name="arrow" size={16} /></button>,
          ])} />}
        </List>
      </Box>}
    </div>
    {rejectedNotice && <Dialog title="Lý do bị từ chối" onClose={() => setRejectedNotice(null)}>
      <div className="detail-edit-form">
        <p className="detail-block">
          <strong>{rejectedNotice.payload?.projectName || rejectedNotice.payload?.projectId}</strong>
          {rejectedNotice.payload?.projectCode && <> · Mã dự án: {rejectedNotice.payload.projectCode}</>}
          {' · Phiên bản '}{rejectedNotice.payload?.revision ?? '—'}
        </p>
        <div className="feedback error" role="status">
          <Icon name="alert" size={18} />
          <span>{rejectedNotice.payload?.rejectionReason || 'Không có lý do chi tiết.'}</span>
        </div>
        {markError && <Feedback>{markError}</Feedback>}
        <div className="inline">
          <button type="button" className="primary" onClick={acknowledgeRejected} disabled={acknowledging}>
            <Icon name="check" size={18} />Đã hiểu
          </button>
        </div>
      </div>
    </Dialog>}
    {report && <Dialog title={detail.data ? 'Báo cáo tuần · ' + detail.data.periodKey : 'Báo cáo tuần'} className="wide-dialog" onClose={() => setReport(null)}>
      {detail.error ? <Feedback>{detail.error.message}</Feedback> : !detail.data ? <Loading /> : <Report detail={detail.data} />}
    </Dialog>}
  </>;
}

const areaFormat = new Intl.NumberFormat('vi-VN', { maximumFractionDigits: 2 });

function Report({ detail }) {
  const projects = detail.snapshot?.projects ?? [];
  return <>
    <p className="detail-block">Chốt lúc <strong>{dateTime(detail.cutoffAt)}</strong> · {formulaLabels[detail.formulaVersion] ?? detail.formulaVersion}</p>
    {projects.length ? projects.map(project => <Box key={project.projectId} title={project.name || project.projectId}
      actions={<Meter value={project.progress} label="Tiến độ dự án trong kỳ" />}>
      <p className="muted">{[
        (project.members?.length ?? 0) + ' thành viên',
        project.citizenCount != null && (project.citizenCount + ' hộ dân'),
        project.totalAreaM2 != null && (areaFormat.format(project.totalAreaM2) + ' m² thu hồi'),
      ].filter(Boolean).join(' · ')}</p>
      <Table label="Kết quả các bước trong kỳ" head={['Bước', 'Thành công', 'Tổng số', 'Tiến độ', 'Hạn']}
        rows={(project.steps ?? []).map(step => [step.stepNo, stepLabel(step.stepNo), step.green, step.total, amount(step.percent),
          step.overdue ? <Badge tone="warning">Quá hạn</Badge> : dateTime(step.end)])} />
    </Box>) : <Empty icon="file">Kỳ này không có dự án thuộc phạm vi báo cáo.</Empty>}
  </>;
}

export function Statistics() {
  const [kind, setKind] = useState('employees');
  const [range, setRange] = useState({});
  const [history, setHistory] = useState(null);
  const names = useEmployeeNames();
  return <>
    <Title title="Thống kê" description="Đối chiếu kết quả và tiến độ theo nhân viên hoặc dự án trong khoảng thời gian được chọn." />
    <Segments label="Nhóm thống kê" items={[[ 'employees', 'Theo nhân viên', 'users' ], [ 'projects', 'Theo dự án', 'folder' ]]} active={kind} onChange={setKind} />
    <div className="page-stack">
      <Box title="Khoảng thời gian" icon="calendar">
        <ActionForm className="range-form" label="Áp dụng khoảng thời gian" run={values => {
          if (values.from && values.to && values.from > values.to) throw new Error('Ngày kết thúc phải từ ngày bắt đầu trở đi.');
          setRange(values); return false;
        }}>
          <Field label="Từ ngày" type="date" name="from" />
          <Field label="Đến ngày" type="date" name="to" />
        </ActionForm>
      </Box>
      <Box title={kind === 'employees' ? 'Kết quả theo nhân viên' : 'Kết quả theo dự án'} icon="chart">
        <List path={'/statistics/' + kind + params(range)} empty="Không có kết quả cho khoảng thời gian này.">
          {(items, page) => <>
            <p className="muted">Số liệu lúc {dateTime(page.asOf)} · {formulaLabels[page.definitionStatus] ?? page.definitionStatus}</p>
            {kind === 'employees' ?
              <Table label="Thống kê theo nhân viên" head={['Nhân viên', 'Số dự án', 'Tỷ lệ hoàn thành', '']}
                rows={items.map(item => [
                  item.employeeId, <strong>{names[item.employeeId] || item.employeeId}</strong>, item.projectCount, <Meter value={item.completionRate} />,
                  <button type="button" className="text-button" onClick={() => setHistory({ name: names[item.employeeId], projects: item.history ?? [] })}>
                    Xem lịch sử <Icon name="arrow" size={16} /></button>,
                ])} /> :
              <Table label="Thống kê theo dự án" head={['Dự án', 'Số hộ', 'Diện tích (m²)', 'Tiến độ', 'Hoàn thành 12 bước', 'Dẫn đầu số người', 'Dẫn đầu tỷ lệ']}
                rows={items.map(item => [item.projectId, <strong>{item.name || item.projectId}</strong>,
                  item.counts?.population ?? 0,
                  item.counts?.totalAreaM2 != null ? areaFormat.format(item.counts.totalAreaM2) : '—',
                  <Meter value={item.progress} />,
                  item.counts?.completedCitizens, (item.successLeaders ?? []).map(person => names[person.employeeId] || person.employeeId).join(', ') || '—',
                  (item.rateLeaders ?? []).map(person => (names[person.employeeId] || person.employeeId) + ' · ' + amount(person.rate)).join(', ') || '—',
                ])} />}
          </>}
        </List>
      </Box>
    </div>
    {history && <Dialog title={history.name ? 'Lịch sử dự án · ' + history.name : 'Lịch sử dự án'} onClose={() => setHistory(null)}>
      {history.projects.length ? <Table label="Lịch sử dự án đã tham gia" head={['Dự án', 'Tham gia lúc', 'Kết thúc']}
        rows={history.projects.map(project => [project.projectId, project.name || project.projectId, dateTime(project.joinedAt), dateTime(project.endedAt)])} />
        : <Empty>Nhân viên này chưa có lịch sử dự án.</Empty>}
    </Dialog>}
  </>;
}
