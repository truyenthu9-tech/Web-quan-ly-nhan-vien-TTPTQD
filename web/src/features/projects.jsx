import React, { useEffect, useReducer, useRef, useState } from 'react';
import { api, params } from '../api/client.js';
import { ActionForm, Badge, Box, Dialog, Empty, Feedback, Field, List, Loading, Meter, ScheduleBadge,
  SearchField, Segments, Table, Title, dateOnly, dateTime, useDebounced, useDetail, useEmployeeNames } from '../components/ui.jsx';
import { Icon } from '../components/icons.jsx';
import { ScheduleEditor } from './schedules.jsx';
import { CreateAccountDialog } from './accounts.jsx';
import Imports from './imports.jsx';
import ProjectCitizens, { CitizenRecordDialog } from './citizens.jsx';

const outcomes = { GRAY: 'Chưa xong', GREEN: 'Đồng ý', RED: 'Từ chối' };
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
const stepHeading = number => (stepNames[number] ? `Bước ${number} : ${stepNames[number]}` : `Bước ${number}`);
const initials = name => name?.trim().split(/\s+/).slice(-2).map(part => part[0]).join('').toUpperCase() || 'NV';

function Overview({ navigate, revision }) {
  const employees = useDetail('/accounts?role=EMPLOYEE&size=1', revision);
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

function Discovery({ userId, onClose, onChanged }) {
  return <Dialog title="Tạo dự án mới" onClose={onClose}>
    <ActionForm label="Tạo dự án" icon="plus" run={async body => {
      const created = await api('/projects', { method: 'POST', headers: { 'Idempotency-Key': crypto.randomUUID() }, body });
      onChanged(
        created?.identityKey ? 'Đã tạo dự án (Mã dự án: ' + created.identityKey + ').' : 'Đã tạo dự án.',
        created ? { id: created.projectId, name: body.name?.trim(), identityKey: created.identityKey, documentRef: body.documentRef?.trim() || null, scheduleStatus: 'NONE', progress: null, createdBy: userId } : null
      );
    }}>
      <Field label="Tên dự án" name="name" required />
      <Field label="Số hiệu văn bản" name="documentRef" hint="Mã dự án sẽ được tự động tạo theo số nguyên." />
    </ActionForm>
  </Dialog>;
}

function parseProjectHash() {
  const raw = window.location.hash.replace(/^#/, '');
  const [pathPart, queryPart = ''] = raw.split('?');
  const parts = pathPart.split('/').filter(Boolean);
  if (parts[0] !== 'projects') return { projectId: null, subview: null, stepNo: null, tab: 'steps' };
  const query = new URLSearchParams(queryPart);
  const subview = parts[2] || null;
  const parsedStep = subview === 'steps' && parts[3] ? Number(parts[3]) : null;
  const stepNo = Number.isInteger(parsedStep) && parsedStep >= 1 && parsedStep <= 12 ? parsedStep : null;
  return {
    projectId: parts[1] || null,
    subview,
    stepNo,
    tab: query.get('tab') || 'steps',
  };
}

export default function Projects({ user, navigate, target, clearTarget }) {
  const director = user.role === 'DIRECTOR';
  const [selected, setSelected] = useState(null);
  const [route, setRoute] = useState(parseProjectHash);
  const [employee, setEmployee] = useState(null);
  const [search, setSearch] = useState('');
  const [mode, setMode] = useState(null);
  const [notice, setNotice] = useState('');
  const projectPanel = useRef(null);
  const projectListRef = useRef(null);
  const employeeListRef = useRef(null);
  const pushedToDetail = useRef(false);
  const pushedSubview = useRef(false);
  const term = useDebounced(search);
  const [revision, reload] = useReducer(value => value + 1, 0);

  const openProject = (project, nextTab = 'steps', replace = false) => {
    const nextHash = '#projects/' + project.id + '?tab=' + nextTab;
    if (replace) window.history.replaceState(null, '', nextHash);
    else window.location.hash = nextHash;
    pushedToDetail.current = !replace;
    pushedSubview.current = false;
    setSelected(project);
    setRoute({ projectId: project.id, subview: null, stepNo: null, tab: nextTab });
    window.scrollTo(0, 0);
  };

  useEffect(() => {
    const syncRoute = () => {
      const next = parseProjectHash();
      if (!next.subview) pushedSubview.current = false;
      setRoute(next);
      if (!next.projectId) {
        pushedToDetail.current = false;
        setSelected(null);
        reload();
      }
    };
    window.addEventListener('hashchange', syncRoute);
    window.addEventListener('popstate', syncRoute);
    return () => {
      window.removeEventListener('hashchange', syncRoute);
      window.removeEventListener('popstate', syncRoute);
    };
  }, []);

  useEffect(() => {
    if (!target?.projectId) return;
    let active = true;
    api('/projects?size=200').then(res => {
      if (!active) return;
      const match = (res?.items ?? []).find(p => p.id === target.projectId);
      if (match) openProject(match, target.tab || 'steps', true);
      clearTarget?.();
    }).catch(() => { if (active) clearTarget?.(); });
    return () => { active = false; };
  }, [target]);

  useEffect(() => {
    if (!route.projectId || selected?.id === route.projectId) return;
    if (director && !employee?.id) return;
    let active = true;
    api('/projects' + params({ employeeId: employee?.id, size: 200 })).then(res => {
      if (!active) return;
      const match = (res?.items ?? []).find(p => p.id === route.projectId);
      if (match) setSelected(match);
    }).catch(() => {});
    return () => { active = false; };
  }, [route.projectId, selected?.id, director, employee?.id]);

  const projectTable = <Box title={employee ? 'Dự án của ' + employee.fullName : 'Danh sách dự án'} icon="folder">
    {director && !employee ? <Empty icon="users">Chọn một nhân viên để xem các dự án được giao.</Empty> :
      <List listRef={projectListRef} path={'/projects' + params({ employeeId: employee?.id })} refresh={revision}
        empty={director ? 'Nhân viên này chưa có dự án.' : 'Bạn chưa có dự án nào.'}>
        {items => <Table label="Danh sách dự án" head={['Dự án', 'Lịch trình', 'Tiến độ', '']}
          onRowClick={id => { const match = items.find(p => p.id === id); if (match) openProject(match); }}
          rows={items.map(project => [
            project.id,
            <div className="row-title">
              <button type="button" className="text-button row-link" onClick={() => openProject(project)}>{project.name}</button>
              <small>{['Mã dự án: ' + project.identityKey, project.documentRef && ('Số hiệu: ' + project.documentRef)].filter(Boolean).join(' · ')}</small>
            </div>,
            <ScheduleBadge status={project.scheduleStatus} />, <Meter value={project.progress} />,
            <button type="button" className="text-button" onClick={() => openProject(project)}>Mở dự án <Icon name="arrow" size={16} /></button>,
          ])} />}
      </List>}
  </Box>;

  if (selected && route.projectId === selected.id) return <ProjectDetail key={selected.id} project={selected} director={director} employee={employee} user={user}
    tab={route.tab} subview={route.subview} stepNo={route.stepNo}
    onTabChange={nextTab => {
      window.history.replaceState(null, '', '#projects/' + selected.id + '?tab=' + nextTab);
      setRoute(prev => ({ ...prev, subview: null, stepNo: null, tab: nextTab }));
    }}
    onOpenSubview={name => {
      const hash = '#projects/' + selected.id + '/' + name + '?tab=' + route.tab;
      if (route.subview) {
        window.history.replaceState(null, '', hash);
      } else {
        pushedSubview.current = true;
        window.location.hash = hash;
      }
      const parts = String(name).split('/');
      const nextStep = parts[0] === 'steps' && parts[1] ? Number(parts[1]) : null;
      setRoute(prev => ({ ...prev, subview: parts[0], stepNo: nextStep }));
      window.scrollTo(0, 0);
    }}
    onCloseSubview={() => {
      const detailHash = '#projects/' + selected.id + '?tab=' + route.tab;
      if (pushedSubview.current && parseProjectHash().subview) {
        pushedSubview.current = false;
        window.history.back();
      } else {
        if (parseProjectHash().subview) window.history.replaceState(null, '', detailHash);
        setRoute(prev => ({ ...prev, subview: null, stepNo: null }));
      }
      window.scrollTo(0, 0);
    }}
    back={() => {
      if (pushedToDetail.current) {
        pushedToDetail.current = false;
        window.history.back();
      } else {
        window.location.hash = '#projects';
        setSelected(null);
        setRoute({ projectId: null, subview: null, stepNo: null, tab: 'steps' });
        reload();
      }
      window.scrollTo(0, 0);
    }} />;

  return <>
    <Title title={director ? 'Theo dõi nhân viên' : 'Dự án của tôi'}
      description={director ? 'Xem phạm vi phụ trách và tình trạng từng dự án.' : 'Theo dõi dự án, lịch trình và hồ sơ trong phần việc được giao.'}>
      {director ? <button type="button" className="primary" onClick={() => setMode('createEmployee')}>
        <Icon name="plus" size={18} />Tạo nhân viên
      </button> : <button type="button" className="primary" onClick={() => setMode('create')}><Icon name="plus" size={18} />Tạo dự án</button>}
    </Title>
    <div className="page-stack">
      {notice && <Feedback tone="success">{notice}</Feedback>}
      {director ? <>
        <Overview navigate={navigate} revision={revision} />
        <div className="layout-split">
          <Box title="Danh sách nhân viên" icon="users" actions={<SearchField label="Tìm nhân viên" value={search} onChange={setSearch} />}>
            <List listRef={employeeListRef} path={'/accounts' + params({ role: 'EMPLOYEE', search: term })} refresh={revision} empty={term ? 'Không tìm thấy nhân viên phù hợp.' : 'Chưa có tài khoản nhân viên.'}>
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
    {mode === 'createEmployee' && <CreateAccountDialog onClose={() => setMode(null)} onCreated={created => {
      setMode(null);
      setNotice('Đã lưu. Tài khoản nhân viên đã được tạo.');
      if (created && employeeListRef.current) employeeListRef.current.prependItem(created, item => item.id);
      else reload();
    }} />}
    {(mode === 'create') && <Discovery userId={user.accountId} onClose={() => setMode(null)} onChanged={message => {
      setMode(null);
      setNotice(message);
      if (projectListRef.current) projectListRef.current.reload();
      else reload();
    }} />}
  </>;
}

function ShareProjectDialog({ project, onClose, onShared }) {
  const [search, setSearch] = useState('');
  const [revision, reload] = useReducer(value => value + 1, 0);
  const [busyId, setBusyId] = useState(null);
  const [feedback, setFeedback] = useState(null);
  const term = useDebounced(search, 150);
  const directory = useDetail('/accounts/employees' + params({ search: term, size: 50 }), revision);
  const memberships = useDetail('/projects/' + project.id + '/memberships?size=200', revision);
  const memberIds = new Set((memberships.data?.items ?? []).map(m => m.employeeId));
  const query = search.trim().toLowerCase();
  const candidates = (directory.data?.items ?? [])
    .filter(person => person.id !== project.createdBy)
    .filter(person => !query || person.fullName?.toLowerCase().includes(query) || person.username?.toLowerCase().includes(query));

  async function invite(person) {
    setBusyId(person.id);
    setFeedback(null);
    try {
      await api('/projects/' + project.id + '/memberships', { method: 'POST', body: { employeeId: person.id } });
      setFeedback({ ok: true, text: 'Đã chia sẻ dự án cho ' + person.fullName + '.' });
      reload();
      onShared?.();
    } catch (error) {
      setFeedback({ ok: false, text: error.message });
    } finally {
      setBusyId(null);
    }
  }

  return <Dialog title={'Chia sẻ dự án · ' + project.name} onClose={onClose}>
    <div className="page-stack">
      <p className="muted">Nhân viên được chia sẻ sẽ làm việc độc lập trên phần việc của mình và không xem được dữ liệu hay tiến độ của người khác.</p>
      <SearchField label="Tìm nhân viên theo tên hoặc tài khoản" value={search} onChange={setSearch} />
      {feedback && <Feedback tone={feedback.ok ? 'success' : 'error'}>{feedback.text}</Feedback>}
      {directory.error ? <Feedback retry={reload}>{directory.error.message}</Feedback> :
        !directory.data ? <Loading>Đang tải danh sách nhân viên…</Loading> :
          candidates.length ? <Table label="Danh sách nhân viên" head={['Nhân viên', '']} rows={candidates.map(person => [
            person.id,
            <div className="person"><span className="avatar" aria-hidden="true">{initials(person.fullName)}</span>
              <div className="row-title"><strong>{person.fullName}</strong><small>{person.username}</small></div></div>,
            memberIds.has(person.id)
              ? <Badge tone="success">Đã chia sẻ</Badge>
              : <button type="button" className="primary" disabled={busyId === person.id} onClick={() => invite(person)}>
                {busyId === person.id ? 'Đang chia sẻ…' : 'Chia sẻ'}
              </button>,
          ])} /> : <Empty icon="users">{search ? 'Không tìm thấy nhân viên phù hợp.' : 'Không có nhân viên khác để chia sẻ.'}</Empty>}
    </div>
  </Dialog>;
}

function ProjectDetail({ project, director, employee, user, tab, subview, stepNo, onTabChange, onOpenSubview, onCloseSubview, back }) {
  const [detailRevision, reloadDetail] = useReducer(value => value + 1, 0);
  const importPage = subview === 'imports' && !director;
  const stepPage = subview === 'steps' && stepNo != null;
  const shareOpen = subview === 'share';
  if (importPage) {
    return <>
      <button type="button" className="text-button" onClick={() => { reloadDetail(); onCloseSubview(); }}>
        <Icon name="back" size={18} /> Quay lại dự án
      </button>
      <Title title={project.name} compact />
      <Imports key={detailRevision} projectId={project.id} project={project} />
    </>;
  }
  if (stepPage) {
    return <>
      <div className="step-nav-bar">
        <button type="button" className="text-button" onClick={onCloseSubview}>
          <Icon name="back" size={18} /> Quay lại quy trình 12 bước
        </button>
        <div className="inline">
          <button type="button" onClick={() => onTabChange('citizens')}>
            <Icon name="users" size={17} /> Hồ sơ người dân phụ trách
          </button>
          {!director && <button type="button" onClick={() => onOpenSubview('imports')}>
            <Icon name="upload" size={17} /> Nhập tài liệu
          </button>}
        </div>
      </div>
      <Title title={stepHeading(stepNo)} description={[project.name, employee?.fullName].filter(Boolean).join(' · ')} compact />
      <Citizens key={stepNo} projectId={project.id} employeeId={employee?.id} step={stepNo} director={director} onSwitchStep={n => onOpenSubview('steps/' + n)} />
    </>;
  }
  const items = [
    ['steps', 'Quy trình', 'map'],
    ['citizens', director ? 'Hồ sơ người dân' : 'Hồ sơ người dân phụ trách', 'users'],
  ];
  if (!director && project.createdBy === user.accountId) items.push(['schedule', 'Lịch trình', 'calendar']);
  if (director) items.push(['members', 'Thành viên', 'users'], ['assignments', 'Chuyển giao', 'swap']);
  return <>
    <button type="button" className="text-button" onClick={back}><Icon name="back" size={18} /> Về danh sách</button>
    <Title title={project.name} description={employee?.fullName || undefined}>
      {(director || project.createdBy === user.accountId) && <button type="button" className="primary" onClick={() => onOpenSubview('share')}>
        <Icon name="users" size={18} />Chia sẻ dự án
      </button>}
      {!director && <button type="button" className="primary" onClick={() => onOpenSubview('imports')}>
        <Icon name="upload" size={18} />Nhập tài liệu
      </button>}
    </Title>
    <Segments label="Nội dung dự án" items={items} active={tab} onChange={onTabChange} />
    {tab === 'steps' && <Progress projectId={project.id} employeeId={employee?.id} revision={detailRevision} onOpenStep={n => onOpenSubview('steps/' + n)} />}
    {tab === 'citizens' && <ProjectCitizens projectId={project.id} director={director} refresh={detailRevision} />}
    {tab === 'schedule' && <ScheduleEditor projectId={project.id} />}
    {tab === 'members' && <Members projectId={project.id} />}
    {tab === 'assignments' && <Assignments projectId={project.id} employeeId={employee.id} />}
    {shareOpen && <ShareProjectDialog project={project} onClose={onCloseSubview} onShared={reloadDetail} />}
  </>;
}

function Assignments({ projectId, employeeId }) {
  const [selected, setSelected] = useState(null);
  const listRef = useRef(null);
  return <Box title="Phần việc đang phụ trách" icon="swap">
    <List listRef={listRef} path={'/projects/' + projectId + '/assignments' + params({ employeeId })} empty="Nhân viên chưa có hồ sơ đang phụ trách.">
      {items => <Table label="Phần việc hiện hành" head={['Mã người dân', 'Họ và tên', 'Bước đã hoàn tất', '']} rows={items.map(row => [
        row.projectCitizenId, row.identityKey, <strong>{row.fullName}</strong>, row.completed + ' / 12',
        <button type="button" className="text-button" onClick={() => setSelected(row)}>Chọn chuyển giao</button>,
      ])} />}
    </List>
    {selected && <Dialog title={'Chuyển giao · ' + selected.fullName} onClose={() => setSelected(null)}>
      <Transfer projectId={projectId} entry={selected} done={() => {
        const removedId = selected.projectCitizenId;
        setSelected(null);
        listRef.current?.removeItem(row => row.projectCitizenId === removedId);
      }} />
    </Dialog>}
  </Box>;
}

function Members({ projectId }) {
  const names = useEmployeeNames();
  const listRef = useRef(null);
  const path = '/projects/' + projectId + '/memberships';
  return <Box title="Nhân viên tham gia" icon="users">
    <List listRef={listRef} path={path} empty="Dự án chưa có thành viên tham gia.">
      {items => <Table label="Nhân viên tham gia" head={['Nhân viên', 'Tham gia lúc', 'Trạng thái', '']} rows={items.map(member => [
        member.id, <strong>{names[member.employeeId] || member.employeeId}</strong>, dateTime(member.joinedAt),
        member.confirmedAt ? <Badge tone="success">Đã xác nhận</Badge> : <Badge tone="warning">Chờ xác nhận</Badge>,
        member.confirmedAt ? null : <ActionForm label="Xác nhận" variant="text-button" run={async () => {
          const confirmed = await api(path + '/' + member.id + '/confirm', { method: 'POST' });
          listRef.current?.updateItems(rows => rows.map(r => r.id === member.id
            ? { ...r, confirmedAt: confirmed?.confirmedAt ?? new Date().toISOString() }
            : r));
          return false;
        }} />,
      ])} />}
    </List>
  </Box>;
}

function Progress({ projectId, employeeId, revision = 0, onOpenStep }) {
  const [localRevision, reload] = useReducer(value => value + 1, 0);
  const { data, error } = useDetail('/projects/' + projectId + '/steps' + params({ employeeId }), revision + ':' + localRevision);
  if (error) return <Feedback retry={reload}>{error.message}</Feedback>;
  if (!data) return <Loading>Đang tải tiến độ…</Loading>;
  return <Box title="Quy trình 12 bước" icon="map" actions={<Meter value={data.projectProgress} label="Tiến độ phạm vi đang xem" />}>
    <div className="step-list">{data.steps.map(item => <button type="button" className="step-row" key={item.stepNo}
      disabled={!item.accessible} onClick={() => onOpenStep(item.stepNo)}>
      <div className="step-main">
        <strong className="step-number">{stepHeading(item.stepNo)}</strong>
        <div className="step-times">
          <small>Bắt đầu: {item.start || item.startsAt ? dateOnly(item.start ?? item.startsAt) : 'Chưa thiết lập'}</small>
          <small>Kết thúc: {item.end || item.endsAt ? dateOnly(item.end ?? item.endsAt) : 'Chưa thiết lập'}</small>
        </div>
      </div>
      <Badge tone={tones[item.color] ?? (item.overdue ? 'warning' : 'neutral')}>
        {item.color === 'GREEN' ? 'Hoàn thành' : item.overdue ? 'Quá hạn' : item.accessible ? 'Đã mở' : 'Chưa mở'}
      </Badge>
      <Meter value={item.percent} label={'Tiến độ ' + stepLabel(item.stepNo)} tone={tones[item.color]} />
    </button>)}</div>
  </Box>;
}

function Citizens({ projectId, employeeId, step, director, onSwitchStep }) {
  const [search, setSearch] = useState('');
  const [status, setStatus] = useState('');
  const [rejecting, setRejecting] = useState(null);
  const [inspectingCitizen, setInspectingCitizen] = useState(null);
  const [busyId, setBusyId] = useState(null);
  const [saveError, setSaveError] = useState(null);
  const listRef = useRef(null);
  const term = useDebounced(search);
  const path = '/projects/' + projectId + '/steps/' + step + '/citizens';
  const stepsInfo = useDetail('/projects/' + projectId + '/steps' + params({ employeeId }));
  const accessibleSteps = (stepsInfo.data?.steps ?? []).filter(s => s.accessible);
  const currentStepIdx = accessibleSteps.findIndex(s => s.stepNo === step);
  const prevStep = currentStepIdx > 0 ? accessibleSteps[currentStepIdx - 1].stepNo : null;
  const nextStep = currentStepIdx >= 0 && currentStepIdx < accessibleSteps.length - 1 ? accessibleSteps[currentStepIdx + 1].stepNo : null;

  function applyResultLocally(projectCitizenId, updated, fallbackNote = '') {
    if (status && status !== updated.status) {
      listRef.current?.reload();
      return;
    }
    listRef.current?.updateItems(items => items.map(item => item.projectCitizenId === projectCitizenId
      ? {
          ...item,
          status: updated.status,
          note: updated.note ?? fallbackNote,
          resultVersion: updated.version,
        }
      : item));
  }

  async function approve(person) {
    setBusyId(person.projectCitizenId);
    setSaveError(null);
    try {
      const updated = await api(path + '/' + person.projectCitizenId + '/result', {
        method: 'PUT',
        body: { status: 'GREEN', note: person.note ?? '', version: person.resultVersion },
      });
      applyResultLocally(person.projectCitizenId, updated, person.note ?? '');
    } catch (error) {
      setSaveError(error.message);
      if (error.status === 409) listRef.current?.reload?.();
    } finally {
      setBusyId(null);
    }
  }

  return <Box title={stepLabel(step) + ' · Người dân và thửa đất'} icon="users" actions={onSwitchStep && (prevStep || nextStep) ? (
    <div className="inline">
      <button type="button" disabled={!prevStep} onClick={() => prevStep && onSwitchStep(prevStep)}>
        <Icon name="back" size={16} />{prevStep ? stepLabel(prevStep) : 'Bước trước'}
      </button>
      <button type="button" disabled={!nextStep} onClick={() => nextStep && onSwitchStep(nextStep)}>
        {nextStep ? stepLabel(nextStep) : 'Bước tiếp'} <Icon name="arrow" size={16} />
      </button>
    </div>
  ) : undefined}>
    <div className="filter-bar">
      <SearchField label="Tìm người dân" value={search} onChange={setSearch} />
      <label className="field">Tình trạng<select value={status} onChange={event => setStatus(event.target.value)}>
        <option value="">Tất cả tình trạng</option>{Object.entries(outcomes).map(([key, label]) => <option key={key} value={key}>{label}</option>)}
      </select></label>
    </div>
    {saveError && <Feedback>{saveError}</Feedback>}
    <List listRef={listRef} path={path + params({ employeeId, search: term, status })} empty="Không có hồ sơ phù hợp trong bước này.">
      {items => <Table label="Người dân và thửa đất" head={['Người dân', 'Số thửa', 'Diện tích (m²)', 'Tình trạng', 'Lý do từ chối / Ghi chú', '']} rows={items.map(person => {
        const lockedByEarlierRejection = person.rejectedStep != null && person.rejectedStep < step;
        const statusBadge = lockedByEarlierRejection
          ? <Badge tone="danger">{'Từ chối · ' + stepLabel(person.rejectedStep)}</Badge>
          : <Badge tone={tones[person.status]}>{outcomes[person.status] ?? person.status}</Badge>;
        return [
          person.projectCitizenId,
          <div className="row-title">
            <strong>{person.fullName}</strong>
            <small>{[person.identityKey, person.address].filter(Boolean).join(' · ')}</small>
          </div>,
          person.parcelCount,
          person.totalAreaM2 == null ? 'Chưa xác định' : person.totalAreaM2 + (person.areaIncomplete ? ' (chưa đủ)' : ''),
          statusBadge,
          person.status === 'RED' && person.note ? person.note : (person.note || '—'),
          <div className="row-actions employee-row-actions">
            <button type="button" className="text-button" onClick={() => setInspectingCitizen(person)}>
              <Icon name="eye" size={16} />Thửa đất &amp; Lịch sử
            </button>
            {director ? null : lockedByEarlierRejection ? (
              <Badge tone="neutral">{'Đã khóa (' + stepLabel(person.rejectedStep) + ')'}</Badge>
            ) : (
              <>
                <button type="button" className="text-button" disabled={busyId != null}
                  onClick={() => approve(person)}>
                  {busyId === person.projectCitizenId ? 'Đang lưu…' : 'Đồng ý'}
                </button>
                <button type="button" className="danger-button" disabled={busyId != null}
                  onClick={() => { setSaveError(null); setRejecting(person); }}>
                  Từ chối
                </button>
              </>
            )}
          </div>,
        ];
      })} />}
    </List>
    {inspectingCitizen && <CitizenRecordDialog projectId={projectId} citizen={inspectingCitizen} stepNo={step} employeeId={employeeId} onClose={() => setInspectingCitizen(null)} />}
    {rejecting && <Dialog title={'Từ chối · ' + rejecting.fullName} onClose={() => setRejecting(null)}>
      <ActionForm label="Xác nhận từ chối" variant="danger-button" icon="check" run={async body => {
        const note = body.note.trim();
        if (!note) throw new Error('Vui lòng nhập lý do từ chối.');
        const updated = await api(path + '/' + rejecting.projectCitizenId + '/result', {
          method: 'PUT',
          body: { status: 'RED', note, version: rejecting.resultVersion },
        }).catch(error => {
          if (error.status === 409) {
            listRef.current?.reload();
            setRejecting(null);
            setSaveError(error.message);
            return null;
          }
          throw error;
        });
        if (!updated) return false;
        const targetId = rejecting.projectCitizenId;
        setRejecting(null);
        applyResultLocally(targetId, updated, note);
        return false;
      }}>
        <Field label="Lý do từ chối" name="note" defaultValue={rejecting.note ?? ''} required maxLength={4000}
          hint="Nhập lý do từ chối cho hồ sơ này." />
      </ActionForm>
      <div className="review-actions">
        <button type="button" onClick={() => setRejecting(null)}>Hủy</button>
      </div>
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
