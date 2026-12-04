import React, { useReducer, useRef, useState } from 'react';
import { api, params } from '../api/client.js';
import { ActionForm, Badge, Box, Dialog, Empty, Feedback, Field, List, Loading, Meter, ScheduleBadge,
  SearchField, Segments, Table, Title, dateTime, useDebounced, useDetail, useEmployeeNames } from '../components/ui.jsx';
import { Icon } from '../components/icons.jsx';
import { ScheduleEditor } from './schedules.jsx';
import Imports from './imports.jsx';
import ProjectCitizens from './citizens.jsx';

const outcomes = { GRAY: 'Chưa xong', GREEN: 'Thành công', RED: 'Từ chối / vướng mắc' };
const tones = { GREEN: 'success', RED: 'danger' };
const stepNames = {
  1: 'Tiếp nhận hồ sơ, xây dựng kế hoạch, ban hành kế hoạch',
  2: 'Triển khai cơ chế bồi thường hỗ trợ',
  3: 'Xác lập hồ sơ giải phóng mặt bằng',
  4: 'Lập dự thảo phương án',
  5: 'Công khai dự thảo phương án tại trụ sở UBND xã và nhà văn hoá thôn',
  6: 'Họp kết thúc công khai dự thảo phương án',
  7: 'Sau khi dân đồng ý Trình phê duyệt phương án',
  8: 'UBND xã phê duyệt',
  9: 'Mời công dân đến UBND xã nhận tiền đền bù',
  10: 'Đề nghị ban hành quyết định thu hồi đất',
  11: 'Bàn giao quyết định cho người có đất cần thu hồi',
  12: 'Bàn giao mặt bằng cho chủ đầu tư',
};
const stepLabel = number => 'Bước ' + String(number).padStart(2, '0');
const initials = name => name?.trim().split(/\s+/).slice(-2).map(part => part[0]).join('').toUpperCase() || 'NV';

function Overview({ navigate, revision }) {
  const employees = useDetail('/accounts?role=EMPLOYEE&size=1');
  const projects = useDetail('/statistics/projects?size=1');
  const schedules = useDetail('/schedules?status=SUBMITTED&size=1');
  const notifications = useDetail('/notifications?unread=true&size=1', revision);
  const counters = [
    ['users', 'Tài khoản nhân viên', employees],
    ['folder', 'Dự án', projects],
    ['calendar', 'Lịch chờ duyệt', schedules],
    ['bell', 'Thông báo chưa đọc', notifications],
  ];
  return <>
    <section className="banner" aria-label="Tổng quan nghiệp vụ">
      <div><h2>Tổng quan nghiệp vụ</h2><p>Duyệt lịch và theo dõi tiến độ hồ sơ theo từng nhân viên.</p></div>
      <button type="button" onClick={() => navigate('schedules')}><Icon name="calendar" size={18} /> Xem lịch chờ duyệt</button>
    </section>
    <div className="stat-grid">{counters.map(([icon, name, counter]) => <div className="stat-card" key={icon}>
      <span className="section-icon"><Icon name={icon} size={18} /></span>
      <strong aria-label={counter.error ? 'Không tải được' : undefined}>{counter.data?.total ?? '—'}</strong>
      <span>{name}</span>
    </div>)}</div>
  </>;
}

function Discovery({ mode, onClose, onChanged }) {
  const [term, setTerm] = useState('');
  return <Dialog title={mode === 'create' ? 'Tạo dự án mới' : 'Tham gia dự án'} onClose={onClose}>
    {mode === 'create' ? <ActionForm label="Tạo dự án" icon="plus" run={async body => {
      await api('/projects', { method: 'POST', headers: { 'Idempotency-Key': crypto.randomUUID() }, body });
      onChanged('Đã tạo dự án.');
    }}>
      <Field label="Mã dự án" name="identityKey" required />
      <Field label="Tên dự án" name="name" required />
      <Field label="Số hiệu văn bản" name="documentRef" />
    </ActionForm> : <>
      <ActionForm label="Tìm theo mã" icon="search" run={body => { setTerm(body.code.trim()); return false; }}>
        <Field label="Mã dự án" name="code" required hint="Nhập mã dự án đã được cung cấp trong buổi phân công." />
      </ActionForm>
      {term && <List path={'/projects/candidates' + params({ documentRef: term })} empty="Không tìm thấy dự án theo mã này.">
        {items => items.map(project => <div key={project.projectId} className="detail-block">
          <strong>{project.name}</strong>
          {project.joined ? <p><Badge tone="success">Đã tham gia</Badge></p> :
            <ActionForm label="Tham gia" run={async () => {
              await api('/projects/' + project.projectId + '/memberships/self', { method: 'POST', body: { confirmationRef: term } });
              onChanged('Đã tham gia dự án.');
            }} />}
        </div>)}
      </List>}
    </>}
  </Dialog>;
}

export default function Projects({ user, navigate }) {
  const director = user.role === 'DIRECTOR';
  const [selected, setSelected] = useState(null);
  const [employee, setEmployee] = useState(null);
  const [search, setSearch] = useState('');
  const [mode, setMode] = useState(null);
  const [notice, setNotice] = useState('');
  const projectPanel = useRef(null);
  const term = useDebounced(search);
  const [revision, reload] = useReducer(value => value + 1, 0);
  const projectTable = <Box title={employee ? 'Dự án của ' + employee.fullName : 'Danh sách dự án'} icon="folder">
    {director && !employee ? <Empty icon="users">Chọn một nhân viên để xem các dự án được giao.</Empty> :
      <List path={'/projects' + params({ employeeId: employee?.id })} refresh={revision}
        empty={director ? 'Nhân viên này chưa có dự án.' : 'Bạn chưa tham gia dự án nào.'}>
        {items => <Table label="Danh sách dự án" head={['Dự án', 'Lịch trình', 'Tiến độ', '']} rows={items.map(project => [
          project.id, <div className="row-title"><strong>{project.name}</strong><small>{project.identityKey}</small></div>,
          <ScheduleBadge status={project.scheduleStatus} />, <Meter value={project.progress} />,
          <button type="button" className="text-button" onClick={() => { setSelected(project); window.scrollTo(0, 0); }}>Mở dự án <Icon name="arrow" size={16} /></button>,
        ])} />}
      </List>}
  </Box>;

  if (selected) return <ProjectDetail key={selected.id} project={selected} director={director} employee={employee} user={user}
    back={() => { setSelected(null); reload(); window.scrollTo(0, 0); }} />;

  return <>
    <Title title={director ? 'Theo dõi nhân viên' : 'Dự án của tôi'}
      description={director ? 'Xem phạm vi phụ trách và tình trạng từng dự án.' : 'Theo dõi dự án, lịch trình và hồ sơ trong phần việc được giao.'}>
      {!director && <>
        <button type="button" onClick={() => setMode('join')}><Icon name="users" size={18} />Tham gia dự án</button>
        <button type="button" className="primary" onClick={() => setMode('create')}><Icon name="plus" size={18} />Tạo dự án</button>
      </>}
    </Title>
    <div className="page-stack">
      {notice && <Feedback tone="success">{notice}</Feedback>}
      {director ? <>
        <Overview navigate={navigate} revision={revision} />
        <div className="layout-split">
          <Box title="Danh sách nhân viên" icon="users" actions={<SearchField label="Tìm nhân viên" value={search} onChange={setSearch} />}>
            <List path={'/accounts' + params({ role: 'EMPLOYEE', search: term })} empty={term ? 'Không tìm thấy nhân viên phù hợp.' : 'Chưa có tài khoản nhân viên.'}>
              {items => <Table label="Danh sách nhân viên" head={['Nhân viên', 'Trạng thái', '']} rows={items.map(person => [
                person.id, <div className="person"><span className="avatar" aria-hidden="true">{initials(person.fullName)}</span>
                  <div className="row-title"><strong>{person.fullName}</strong><small>{person.username}</small></div></div>,
                <Badge tone={person.active ? 'success' : 'neutral'}>{person.active ? 'Hoạt động' : 'Vô hiệu hóa'}</Badge>,
                <button type="button" className={employee?.id === person.id ? 'primary' : 'text-button'} onClick={() => {
                  setEmployee(person);
                  requestAnimationFrame(() => projectPanel.current?.scrollIntoView({ block: 'nearest' }));
                }}
                  aria-pressed={employee?.id === person.id}>Xem dự án <Icon name="chevron" size={16} /></button>,
              ])} />}
            </List>
          </Box>
          <div className="project-panel" ref={projectPanel}>{projectTable}</div>
        </div>
      </> : projectTable}
    </div>
    {mode && <Discovery mode={mode} onClose={() => setMode(null)} onChanged={message => { setMode(null); setNotice(message); reload(); }} />}
  </>;
}

function ProjectDetail({ project, director, employee, user, back }) {
  const [tab, setTab] = useState('steps');
  const items = [['steps', '12 bước', 'map']];
  if (!director && project.createdBy === user.accountId) items.push(['schedule', 'Lịch trình', 'calendar']);
  if (!director) items.push(['imports', 'Nhập tài liệu', 'upload']);
  if (director) items.push(['members', 'Thành viên', 'users'], ['assignments', 'Chuyển giao', 'swap']);
  return <>
    <button type="button" className="text-button" onClick={back}><Icon name="back" size={18} /> Về danh sách</button>
    <Title title={project.name} description={[project.identityKey, employee?.fullName].filter(Boolean).join(' · ')}>
      <ScheduleBadge status={project.scheduleStatus} />
    </Title>
    <Segments label="Nội dung dự án" items={items} active={tab} onChange={setTab} />
    {tab === 'steps' && <Progress projectId={project.id} employeeId={employee?.id} director={director} />}
    {tab === 'schedule' && <ScheduleEditor projectId={project.id} />}
    {tab === 'imports' && <Imports projectId={project.id} />}
    {tab === 'members' && <Members projectId={project.id} />}
    {tab === 'assignments' && <Assignments projectId={project.id} employeeId={employee.id} />}
  </>;
}

function Assignments({ projectId, employeeId }) {
  const [selected, setSelected] = useState(null);
  const [revision, reload] = useReducer(value => value + 1, 0);
  return <Box title="Phần việc đang phụ trách" icon="swap">
    <List path={'/projects/' + projectId + '/assignments' + params({ employeeId })} refresh={revision} empty="Nhân viên chưa có hồ sơ đang phụ trách.">
      {items => <Table label="Phần việc hiện hành" head={['Mã người dân', 'Họ và tên', 'Bước đã hoàn tất', '']} rows={items.map(row => [
        row.projectCitizenId, row.identityKey, <strong>{row.fullName}</strong>, row.completed + ' / 12',
        <button type="button" className="text-button" onClick={() => setSelected(row)}>Chọn chuyển giao</button>,
      ])} />}
    </List>
    {selected && <Dialog title={'Chuyển giao · ' + selected.fullName} onClose={() => setSelected(null)}>
      <Transfer projectId={projectId} entry={selected} done={() => { setSelected(null); reload(); }} />
    </Dialog>}
  </Box>;
}

function Members({ projectId }) {
  const [revision, reload] = useReducer(value => value + 1, 0);
  const names = useEmployeeNames();
  const path = '/projects/' + projectId + '/memberships';
  return <Box title="Nhân viên tham gia" icon="users">
    <List path={path} refresh={revision} empty="Dự án chưa có thành viên tham gia.">
      {items => <Table label="Nhân viên tham gia" head={['Nhân viên', 'Tham gia lúc', 'Trạng thái', '']} rows={items.map(member => [
        member.id, <strong>{names[member.employeeId] || member.employeeId}</strong>, dateTime(member.joinedAt),
        member.confirmedAt ? <Badge tone="success">Đã xác nhận</Badge> : <Badge tone="warning">Chờ xác nhận</Badge>,
        member.confirmedAt ? null : <ActionForm label="Xác nhận" variant="text-button" run={async () => {
          await api(path + '/' + member.id + '/confirm', { method: 'POST' }); reload(); return false;
        }} />,
      ])} />}
    </List>
  </Box>;
}

function Progress({ projectId, employeeId, director }) {
  const [step, setStep] = useState(null);
  const citizenPanel = useRef(null);
  const [revision, reload] = useReducer(value => value + 1, 0);
  const { data, error } = useDetail('/projects/' + projectId + '/steps' + params({ employeeId }), revision);
  if (error) return <><Feedback retry={reload}>{error.message}</Feedback><ProjectCitizens projectId={projectId} director={director} onChanged={reload} /></>;
  if (!data) return <Loading>Đang tải tiến độ…</Loading>;
  return <>
    <Box title="Quy trình 12 bước" icon="map" actions={<Meter value={data.projectProgress} label="Tiến độ phạm vi đang xem" />}>
      <div className="step-list">{data.steps.map(item => <button type="button" className="step-row" key={item.stepNo}
        disabled={!item.accessible} aria-pressed={step === item.stepNo} onClick={() => {
          setStep(item.stepNo);
          requestAnimationFrame(() => citizenPanel.current?.scrollIntoView({ block: 'nearest' }));
        }}>
        <span className="step-main">
          <strong className="step-number">
            Bước {item.stepNo}{stepNames[item.stepNo] && ' : ' + stepNames[item.stepNo]}
          </strong>
          <small>{item.start || item.startsAt ? dateTime(item.start ?? item.startsAt) + ' → ' + dateTime(item.end ?? item.endsAt) : 'Chưa có thời gian hiệu lực'}</small>
        </span>
        <Badge tone={tones[item.color] ?? (item.overdue ? 'warning' : 'neutral')}>
          {item.color === 'GREEN' ? 'Hoàn thành' : item.overdue ? 'Quá hạn' : item.accessible ? 'Đã mở' : 'Chưa mở'}
        </Badge>
        <Meter value={item.percent} label={'Tiến độ ' + stepLabel(item.stepNo)} tone={tones[item.color]} />
      </button>)}</div>
    </Box>
    <ProjectCitizens projectId={projectId} director={director} onChanged={reload} />
    {step && <div ref={citizenPanel}>
      <Citizens key={step + '-' + revision} projectId={projectId} employeeId={employeeId} step={step} director={director} onSaved={reload} />
    </div>}
  </>;
}

function Citizens({ projectId, employeeId, step, director, onSaved }) {
  const [search, setSearch] = useState('');
  const [status, setStatus] = useState('');
  const [entry, setEntry] = useState(null);
  const [resultStatus, setResultStatus] = useState('GRAY');
  const [revision, reload] = useReducer(value => value + 1, 0);
  const term = useDebounced(search);
  const path = '/projects/' + projectId + '/steps/' + step + '/citizens';
  return <Box title={stepLabel(step) + ' · Người dân và thửa đất'} icon="users">
    <div className="filter-bar">
      <SearchField label="Tìm người dân" value={search} onChange={setSearch} />
      <label className="field">Kết quả<select value={status} onChange={event => setStatus(event.target.value)}>
        <option value="">Tất cả kết quả</option>{Object.entries(outcomes).map(([key, label]) => <option key={key} value={key}>{label}</option>)}
      </select></label>
    </div>
    <List path={path + params({ employeeId, search: term, status })} refresh={revision} empty="Không có hồ sơ phù hợp trong bước này.">
      {items => <Table label="Người dân và thửa đất" head={['Người dân', 'Số thửa', 'Diện tích (m²)', 'Kết quả', '']} rows={items.map(person => [
        person.projectCitizenId, <div className="row-title"><strong>{person.fullName}</strong><small>{person.identityKey}</small></div>,
        person.parcelCount, person.totalAreaM2 == null ? 'Chưa xác định' : person.totalAreaM2 + (person.areaIncomplete ? ' (chưa đủ)' : ''),
        <Badge tone={tones[person.status]}>{outcomes[person.status]}</Badge>,
        <button type="button" className="text-button" onClick={() => {
          setResultStatus(person.status);
          setEntry(person);
        }}>Chi tiết</button>,
      ])} />}
    </List>
    {entry && <Dialog title={entry.fullName} onClose={() => setEntry(null)}>
      {entry.note && <p className="detail-block">{entry.note}</p>}
      <List path={'/projects/' + projectId + '/citizens/' + entry.projectCitizenId + '/parcels' + params({ employeeId, stepNo: step })} empty="Hồ sơ này chưa có thửa đất.">
        {items => <Table label="Các thửa đất" head={['Địa bàn', 'Tờ bản đồ', 'Số thửa', 'Diện tích (m²)', 'Mục đích', 'Hoa màu', 'Đặc điểm']}
          rows={items.map(parcel => [parcel.id, parcel.locality, parcel.mapSheet, parcel.parcelNo, parcel.areaM2, parcel.landUse, parcel.crops, parcel.characteristics])} />}
      </List>
      {!director && <ActionForm label="Lưu kết quả" icon="check" run={async body => {
        const note = body.note.trim();
        if (body.status === 'RED' && !note) throw new Error('Vui lòng nhập lý do từ chối hoặc vướng mắc vào ô Ghi chú.');
        await api(path + '/' + entry.projectCitizenId + '/result', { method: 'PUT', body: { ...body, note, version: entry.resultVersion } });
        setEntry(null); reload(); onSaved();
      }}>
        <label className="field">Kết quả<select name="status" value={resultStatus} onChange={event => setResultStatus(event.target.value)}>
          {Object.entries(outcomes).map(([key, label]) => <option key={key} value={key}>{label}</option>)}
        </select></label>
        <Field label="Ghi chú" name="note" defaultValue={entry.note ?? ''} required={resultStatus === 'RED'} maxLength={4000}
          hint={resultStatus === 'RED' ? 'Nhập lý do từ chối hoặc nội dung vướng mắc để lưu kết quả.' : 'Có thể ghi thêm nội dung làm việc.'} />
      </ActionForm>}
    </Dialog>}
  </Box>;
}

function Transfer({ projectId, entry, done }) {
  const { data, error } = useDetail('/projects/' + projectId + '/memberships?size=200');
  const names = useEmployeeNames();
  if (error) return <Feedback>{error.message}</Feedback>;
  if (!data) return <Loading />;
  const targets = data.items.filter(member => member.id !== entry.membershipId);
  if (!targets.length) return <Empty icon="users">Dự án chưa có thành viên khác để nhận hồ sơ.</Empty>;
  return <ActionForm label="Xác nhận chuyển giao" icon="swap" run={async body => {
    await api('/projects/' + projectId + '/citizens/' + entry.projectCitizenId + '/transfer', {
      method: 'POST', body: { ...body, fromMembershipId: entry.membershipId },
    });
    done();
  }}><p className="muted">Lịch sử và kết quả đã ghi của hồ sơ được giữ lại khi chuyển giao.</p>
    <label className="field">Nhân viên nhận<select name="toMembershipId" required defaultValue="">
      <option value="" disabled>Chọn nhân viên</option>{targets.map(member => <option key={member.id} value={member.id}>{names[member.employeeId] || member.employeeId}</option>)}
    </select></label>
  </ActionForm>;
}
