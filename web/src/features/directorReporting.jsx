import React, { useReducer, useState } from 'react';
import { api, params } from '../api/client.js';
import { ActionForm, Badge, Box, Dialog, Empty, Feedback, Field, List, Loading, Meter, Segments, Table, Title,
  amount, dateTime, useDetail, useEmployeeNames } from '../components/ui.jsx';
import { Icon } from '../components/icons.jsx';

const formulaLabels = { MEAN_12: 'Trung bình 12 bước', COMPLETED_STEPS: 'Tỷ lệ số bước hoàn thành' };
const stepLabel = number => 'Bước ' + String(number).padStart(2, '0');

export function Notices() {
  const [revision, reload] = useReducer(value => value + 1, 0);
  const [report, setReport] = useState(null);
  const [unread, setUnread] = useState(false);
  const detail = useDetail(report && '/reports/weekly/' + report);
  return <>
    <Title title="Thông báo và báo cáo" description="Theo dõi cảnh báo tiến độ và tra cứu các kỳ báo cáo đã chốt." />
    <div className="page-stack">
      <Box title="Thông báo nội bộ" icon="bell" actions={<label className="check-control">
        <input type="checkbox" checked={unread} onChange={event => setUnread(event.target.checked)} /> Chỉ hiện mục chưa đọc
      </label>}>
        <List path={'/notifications' + params({ unread })} refresh={revision} empty={unread ? 'Bạn đã đọc hết thông báo.' : 'Chưa có thông báo nào.'}>
          {items => <div className="notice-list">{items.map(item => {
            const weekly = item.type === 'WEEKLY';
            return <article key={item.id} className="notice-row" data-unread={!item.readAt}>
              <span className="section-icon"><Icon name={weekly ? 'file' : 'alert'} size={18} /></span>
              <div><h3>{weekly ? 'Báo cáo tuần ' + item.payload.periodKey : 'Cảnh báo quá hạn'}</h3>
                {weekly ? <button type="button" className="text-button" onClick={() => setReport(item.payload.reportId)}>Xem báo cáo</button> :
                  <p>{item.payload.projectName || item.payload.projectId} · {stepLabel(item.payload.stepNo)} · {item.payload.green}/{item.payload.total} hồ sơ hoàn thành</p>}
                <div className="inline"><small>{dateTime(item.createdAt)}</small><Badge tone={item.readAt ? 'neutral' : 'info'}>{item.readAt ? 'Đã đọc' : 'Chưa đọc'}</Badge></div>
              </div>
              {!item.readAt && <ActionForm label="Đánh dấu đã đọc" variant="secondary" run={async () => {
                await api('/notifications/' + item.id + '/read', { method: 'PATCH', body: { read: true } });
                reload();
                window.dispatchEvent(new Event('ptqd:notifications-changed'));
                return false;
              }} />}
            </article>;
          })}</div>}
        </List>
      </Box>
      <Box title="Lịch sử báo cáo tuần" icon="file">
        <List path="/reports/weekly" empty="Chưa có báo cáo tuần trong phạm vi của bạn.">
          {items => <Table label="Lịch sử báo cáo tuần" head={['Kỳ báo cáo', 'Thời điểm chốt', '']} rows={items.map(item => [
            item.id, <strong>{item.periodKey}</strong>, dateTime(item.cutoffAt),
            <button type="button" className="text-button" onClick={() => setReport(item.id)}>Mở báo cáo <Icon name="arrow" size={16} /></button>,
          ])} />}
        </List>
      </Box>
    </div>
    {report && <Dialog title={detail.data ? 'Báo cáo tuần · ' + detail.data.periodKey : 'Báo cáo tuần'} className="wide-dialog" onClose={() => setReport(null)}>
      {detail.error ? <Feedback>{detail.error.message}</Feedback> : !detail.data ? <Loading /> : <Report detail={detail.data} />}
    </Dialog>}
  </>;
}

function Report({ detail }) {
  const projects = detail.snapshot?.projects ?? [];
  return <>
    <p className="detail-block">Chốt lúc <strong>{dateTime(detail.cutoffAt)}</strong> · {formulaLabels[detail.formulaVersion] ?? detail.formulaVersion}</p>
    {projects.length ? projects.map(project => <Box key={project.projectId} title={project.name || project.projectId}
      actions={<Meter value={project.progress} label="Tiến độ dự án trong kỳ" />}>
      <p className="muted">{project.members?.length ?? 0} thành viên trong kỳ</p>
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
              <EmployeeStatistics items={items} names={names} onHistory={setHistory} /> :
              <Table label="Thống kê theo dự án" head={['Dự án', 'Tiến độ', 'Hoàn thành 12 bước', 'Dẫn đầu số người', 'Dẫn đầu tỷ lệ']}
                rows={items.map(item => [item.projectId, <strong>{item.name || item.projectId}</strong>, <Meter value={item.progress} />,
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

function EmployeeStatistics({ items, names, onHistory }) {
  const [search, setSearch] = useState('');
  const [filter, setFilter] = useState('all');
  const [sort, setSort] = useState('late');

  const lateRate = item => item.dueSteps ? 100 * item.lateSteps / item.dueSteps : null;
  const visible = items.filter(item => {
    const name = names[item.employeeId] || item.employeeId;
    return name.toLocaleLowerCase('vi-VN').includes(search.toLocaleLowerCase('vi-VN')) &&
      (filter === 'all' || item.lateSteps > 0);
  }).sort((a, b) => {
    if (sort === 'late') {
      const difference = (lateRate(b) ?? -1) - (lateRate(a) ?? -1);
      if (difference) return difference;
    }
    return (names[a.employeeId] || a.employeeId).localeCompare(names[b.employeeId] || b.employeeId, 'vi-VN');
  });

  return <div className="staff-statistics">
    <div className="staff-statistics__filters">
      <label className="field"><span>Tìm nhân viên</span>
        <input type="search" value={search} onChange={event => setSearch(event.target.value)} placeholder="Tên nhân viên" />
      </label>
      <label className="field"><span>Hiển thị</span>
        <select value={filter} onChange={event => setFilter(event.target.value)}>
          <option value="all">Tất cả nhân viên</option>
          <option value="late">Có bước đang chậm</option>
        </select>
      </label>
      <label className="field"><span>Sắp xếp</span>
        <select value={sort} onChange={event => setSort(event.target.value)}>
          <option value="late">Tỷ lệ chậm cao nhất</option>
          <option value="name">Tên nhân viên</option>
        </select>
      </label>
    </div>
    <p className="muted staff-statistics__note">Tỷ lệ chậm = số bước đang quá hạn và chưa hoàn tất / số bước đã đến hạn có hồ sơ, tính trên dự án nhân viên đang tham gia. Khoảng thời gian phía trên lọc kỳ tham gia dự án; tỷ lệ chậm phản ánh hiện trạng. Tìm kiếm và sắp xếp áp dụng trên trang kết quả đang xem. API chưa cung cấp số tháng chậm hoặc tần suất chậm trong quá khứ.</p>
    {visible.length ?
      <div className="staff-statistics__grid">{visible.map(item => {
        const name = names[item.employeeId] || item.employeeId;
        const rate = lateRate(item);
        const missingScore = item.dueSteps == null || item.lateSteps == null;
        return <article className="staff-statistics__card" key={item.employeeId}>
          <div className="staff-statistics__person"><span className="avatar" aria-hidden="true">{name.slice(0, 2).toLocaleUpperCase('vi-VN')}</span>
            <div><h3>{name}</h3><small>{item.projectCount} dự án trong kỳ</small></div>
          </div>
          <div className="staff-statistics__summary">
            <div className={`staff-statistics__ring${rate === 0 ? ' staff-statistics__ring--good' : ''}`} style={{ '--late-rate': rate ?? 0 }} role="img"
              aria-label={missingScore ? 'Chưa tải được dữ liệu bước chậm' : rate == null ? 'Chưa có bước đến hạn để tính tỷ lệ chậm' : 'Tỷ lệ bước đang chậm ' + amount(rate)}>
              <span><strong>{rate == null ? '—' : amount(rate)}</strong><small>bước chậm</small></span>
            </div>
            <div className="staff-statistics__metrics">
              <p><strong>{item.lateSteps ?? '—'}</strong><span>Bước đang chậm</span></p>
              <p><strong>{item.dueSteps ?? '—'}</strong><span>Bước đã đến hạn</span></p>
              <p><strong>{amount(item.completionRate)}</strong><span>Tỷ lệ hoàn thành</span></p>
              <p><strong>—</strong><span>Tháng có chậm</span></p>
            </div>
          </div>
          {missingScore && <p className="muted">Chưa tải được tiến độ bước của nhân viên này.</p>}
          <button type="button" className="text-button staff-statistics__history" onClick={() => onHistory({ name, projects: item.history ?? [] })}>
            Xem lịch sử dự án <Icon name="arrow" size={16} />
          </button>
        </article>;
      })}</div> : <Empty>Không có nhân viên phù hợp với bộ lọc trên trang này.</Empty>}
  </div>;
}
