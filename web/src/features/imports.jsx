import React, { useEffect, useReducer, useRef, useState } from 'react';
import { api, current } from '../api/client.js';
import { ActionForm, Badge, Box, Dialog, Feedback, Field, List, Loading, Table, useDetail } from '../components/ui.jsx';
import { Icon } from '../components/icons.jsx';

const fields = {
  fullName: 'Họ và tên', address: 'Địa chỉ', assignedEmployee: 'Nhân viên phụ trách',
  identityKey: 'Mã người dân nội bộ', projectName: 'Dự án thực hiện', processingStatus: 'Trạng thái xử lý',
  locality: 'Địa bàn thửa', mapSheet: 'Tờ bản đồ', parcelNo: 'Số hiệu thửa đất', areaM2: 'Diện tích (m²)',
  landUse: 'Mục đích sử dụng', crops: 'Hoa màu', characteristics: 'Đặc điểm / Văn bản',
};
const statuses = {
  QUEUED: ['Đang chờ đọc', 'neutral'], PROCESSING: ['Đang đọc', 'info'], REVIEW: ['Chờ kiểm tra', 'warning'],
  CONFIRMING: ['Đang xác nhận', 'info'], CONFIRMED: ['Đã xác nhận', 'success'], FAILED: ['Có lỗi', 'danger'],
};
const issueMessages = {
  ALREADY_ASSIGNED: 'Người dân đang do nhân viên khác phụ trách.',
  IDENTITY_CONFLICT: 'Thông tin hồ sơ không khớp với mã người dân.',
  DUPLICATE_PARCEL: 'Thửa đất đã có trong hồ sơ.',
  DUPLICATE_ROW: 'Dòng hoặc thửa trùng với dòng khác trong lô.',
  ROW_ALREADY_CONFIRMED: 'Dòng này đã được xác nhận.',
  INVALID_AREA: 'Diện tích chưa hợp lệ.',
  MISSING_SOURCE: 'Dòng này thiếu vị trí nguồn.',
};
const pending = status => ['QUEUED', 'PROCESSING', 'CONFIRMING'].includes(status);
const issueLabel = code => issueMessages[code] ?? (code?.startsWith('MISSING_') ? 'Thiếu ' + (fields[code.slice(8)] ?? 'trường bắt buộc') : code);
const printable = value => typeof value === 'object' && value !== null ? Object.values(value).join(' · ') : value;

function ImportStatus({ status }) {
  const [label, tone] = statuses[status] ?? [status, 'neutral'];
  return <Badge tone={tone}>{label}</Badge>;
}

function formatParcelAndSheet(draft) {
  if (draft?.parcelNo && draft?.mapSheet) return `Thửa ${draft.parcelNo}, tờ bản đồ ${draft.mapSheet}`;
  if (draft?.parcelNo) return `Thửa ${draft.parcelNo}`;
  return draft?.parcelAndSheet || '';
}

function parseParcelAndSheet(text, fallback) {
  const value = text.trim();
  const match = value.match(/^thửa\s+(.+?)\s*,\s*tờ(?:\s+bản\s+đồ)?\s+(\S+)$/iu);
  if (match) return { parcelNo: match[1].trim(), mapSheet: match[2].trim(), parcelAndSheet: value };
  return { parcelNo: fallback?.parcelNo ?? '', mapSheet: fallback?.mapSheet ?? '', parcelAndSheet: value };
}

function normalizeAreaInput(text) {
  const raw = text.trim().replace(/\s*m[²2]\s*$/iu, '').trim();
  if (!raw) return '';
  if (raw.includes(',')) return raw.replaceAll('.', '').replace(',', '.');
  if (/^\d{1,3}(\.\d{3})+$/.test(raw)) return raw.replaceAll('.', '');
  return raw;
}

function autoIdentityKey(row) {
  return row.draftData?.identityKey || ('HS-' + row.rowId.slice(0, 8).toUpperCase());
}

function rowMissingFields(row) {
  const draft = row.draftData ?? {};
  const missing = [];
  if (!String(autoIdentityKey(row)).trim()) missing.push('Mã hồ sơ');
  if (!String(draft.fullName ?? '').trim()) missing.push('Họ tên chủ sử dụng đất');
  if (!String(draft.parcelNo ?? '').trim() || !String(draft.mapSheet ?? '').trim()) missing.push('Số thửa / Tờ bản đồ');
  const area = String(draft.areaM2 ?? '').trim();
  if (!area || Number.isNaN(Number(area)) || Number(area) < 0) missing.push('Diện tích dự kiến thu hồi');
  return missing;
}

async function fetchAllBatchRows(batchPath) {
  const all = [];
  for (let page = 0; ; page++) {
    const res = await api(`${batchPath}/rows?page=${page}&size=200`);
    all.push(...(res.items ?? []));
    if (!res.items?.length || all.length >= (res.total ?? 0)) break;
  }
  return all;
}

function findDuplicateGroups(rows) {
  const unconfirmed = rows.filter(row => !row.confirmed);
  const bySignature = new Map();
  for (const row of unconfirmed) {
    const draft = row.draftData ?? {};
    const name = String(draft.fullName ?? '').trim().toLowerCase();
    const parcel = String(draft.parcelNo ?? '').trim().toLowerCase();
    const sheet = String(draft.mapSheet ?? '').trim().toLowerCase();
    const key = parcel && sheet ? `${name}|${parcel}|${sheet}` : `name:${name}`;
    if (!name && !(parcel && sheet)) continue;
    const list = bySignature.get(key) ?? [];
    list.push(row);
    bySignature.set(key, list);
  }
  const groups = [];
  for (const list of bySignature.values()) {
    if (list.length > 1) {
      const sample = list[0].draftData ?? {};
      groups.push({
        key: list.map(r => r.rowId).join('-'),
        label: [sample.fullName || 'Chưa có họ tên', formatParcelAndSheet(sample)].filter(Boolean).join(' · '),
        rows: list,
      });
    }
  }
  return groups;
}

function RowDialog({ row, editable, stale, project, user, save, onClose }) {
  const actorId = user?.accountId ?? current()?.accountId;
  const { data: projectPage } = useDetail('/projects?size=200');
  const createdProjects = (projectPage?.items ?? []).filter(item => item.createdBy === actorId || item.id === project?.id);
  if (!projectPage && project && !createdProjects.some(item => item.id === project.id)) createdProjects.push(project);

  const generatedCode = autoIdentityKey(row);
  const initialProjectName = createdProjects.some(item => item.name === row.draftData?.projectName)
    ? row.draftData.projectName
    : (project?.name ?? createdProjects[0]?.name ?? '');

  const [values, setValues] = useState(() => ({
    identityKey: generatedCode,
    fullName: row.draftData?.fullName ?? '',
    projectName: initialProjectName,
    parcelAndSheet: formatParcelAndSheet(row.draftData),
    areaM2: row.draftData?.areaM2 ?? '',
    characteristics: row.draftData?.characteristics ?? '',
  }));
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const canEdit = editable && !row.confirmed;

  useEffect(() => {
    if (!projectPage) return;
    setValues(prev => {
      if (createdProjects.some(item => item.name === prev.projectName)) return prev;
      const matched = createdProjects.find(item => item.name === row.draftData?.projectName)?.name
        ?? (project?.name ?? createdProjects[0]?.name ?? '');
      return { ...prev, projectName: matched };
    });
  }, [projectPage, actorId]);

  const detailFields = [
    ['identityKey', 'Mã hồ sơ'],
    ['fullName', 'Họ tên chủ sử dụng đất'],
    ['projectName', 'Dự án thực hiện'],
    ['parcelAndSheet', 'Số thửa / Tờ bản đồ'],
    ['areaM2', 'Diện tích dự kiến thu hồi'],
    ['characteristics', 'Văn bản / Nguồn công khai'],
  ];

  async function handleSubmit(event) {
    event.preventDefault();
    if (!canEdit || busy) return;
    setBusy(true);
    setError(null);
    try {
      const parcel = parseParcelAndSheet(values.parcelAndSheet, row.draftData);
      await save({
        identityKey: generatedCode,
        fullName: values.fullName.trim(),
        projectName: values.projectName,
        parcelNo: parcel.parcelNo,
        mapSheet: parcel.mapSheet,
        parcelAndSheet: parcel.parcelAndSheet,
        areaM2: normalizeAreaInput(values.areaM2),
        characteristics: values.characteristics.trim(),
      });
    } catch (err) {
      setError(err.message);
    } finally {
      setBusy(false);
    }
  }

  return <Dialog title={row.draftData?.fullName || 'Chi tiết người dân'} onClose={onClose}>
    {stale && <Feedback>Lô đã thay đổi. Đóng và mở lại dòng để xem phiên bản mới.</Feedback>}
    <form className="detail-edit-form" onSubmit={handleSubmit}>
      <div className="table-scroll">
        <table className="detail-edit-table" aria-label="Chi tiết người dân">
          <thead><tr><th scope="col">Trường</th><th scope="col">Thông tin</th></tr></thead>
          <tbody>
            {detailFields.map(([key, label]) => <tr key={key}>
              <td><label htmlFor={'row-field-' + key}>{label}</label></td>
              <td>
                {key === 'projectName' ? (
                  <select id="row-field-projectName" aria-label={label}
                    disabled={!canEdit || busy || !createdProjects.length}
                    value={values.projectName}
                    onChange={event => setValues(prev => ({ ...prev, projectName: event.target.value }))}>
                    {createdProjects.length
                      ? createdProjects.map(item => <option key={item.id} value={item.name}>{item.name}</option>)
                      : <option value="">{projectPage ? 'Chưa có dự án do bạn tạo' : 'Đang tải dự án…'}</option>}
                  </select>
                ) : (
                  <input id={'row-field-' + key} type="text"
                    readOnly={key === 'identityKey' || !canEdit}
                    disabled={key === 'identityKey' || busy}
                    aria-label={label}
                    inputMode={key === 'areaM2' ? 'decimal' : undefined}
                    value={values[key]}
                    onChange={event => setValues(prev => ({ ...prev, [key]: event.target.value }))} />
                )}
              </td>
            </tr>)}
          </tbody>
        </table>
      </div>
      {error && <Feedback>{error}</Feedback>}
      {canEdit ? <div className="review-actions">
        <button type="submit" className="primary" disabled={busy}>
          <Icon name="check" size={18} />{busy ? 'Đang lưu…' : 'Lưu'}
        </button>
        <button type="button" onClick={onClose} disabled={busy}>Hủy</button>
      </div> : <div className="review-actions">
        <button type="button" onClick={onClose}>Đóng</button>
      </div>}
    </form>
  </Dialog>;
}

function Batch({ id, onChanged, project, user }) {
  const [revision, reload] = useReducer(value => value + 1, 0);
  const [edit, setEdit] = useState(null);
  const [selected, setSelected] = useState([]);
  const [checkResult, setCheckResult] = useState(null);
  const [allRows, setAllRows] = useState([]);
  const [mergingKey, setMergingKey] = useState(null);
  const [mergeError, setMergeError] = useState(null);
  const previousStatus = useRef(null);
  const confirmAttempt = useRef(null);
  const path = '/imports/' + id;
  const { data, error, updating } = useDetail(path, revision);
  const processing = pending(data?.status);

  useEffect(() => {
    if (!processing || error) return undefined;
    const timer = setTimeout(reload, 1150);
    return () => clearTimeout(timer);
  }, [processing, revision, error]);

  useEffect(() => {
    if (!data) return;
    if (pending(previousStatus.current) && !pending(data.status)) onChanged();
    previousStatus.current = data.status;
  }, [data, onChanged]);

  useEffect(() => {
    setSelected([]);
    setCheckResult(null);
  }, [data?.revision]);

  useEffect(() => {
    if (!data || !['REVIEW', 'CONFIRMED'].includes(data.status)) return;
    let active = true;
    fetchAllBatchRows(path).then(rows => { if (active) setAllRows(rows); }).catch(() => {});
    return () => { active = false; };
  }, [path, data?.status, data?.revision, revision]);

  function changed() { reload(); onChanged(); }
  if (error) return <Feedback retry={reload}>{error.message}</Feedback>;
  if (!data) return <Loading>Đang tải lô tài liệu…</Loading>;
  const editable = data.status === 'REVIEW' && !processing && !updating;
  const rowsVisible = data.status === 'REVIEW' || data.status === 'CONFIRMED';

  async function runDuplicateAndCompletenessCheck() {
    const rows = await fetchAllBatchRows(path);
    setAllRows(rows);
    const unconfirmed = rows.filter(row => !row.confirmed);
    const missingRows = unconfirmed.filter(row => rowMissingFields(row).length > 0);
    const duplicateGroups = findDuplicateGroups(rows);
    const backendValidation = await api(path + '/validate', { method: 'POST', body: { revision: data.revision } });
    setCheckResult({
      totalChecked: unconfirmed.length,
      missingCount: missingRows.length,
      duplicateGroups,
      issues: backendValidation.issues ?? [],
    });
    return false;
  }

  async function mergeGroup(group) {
    setMergingKey(group.key);
    setMergeError(null);
    try {
      await api(path + '/merge', {
        method: 'POST',
        body: { revision: data.revision, rowIds: group.rows.map(row => row.rowId) },
      });
      setCheckResult(null);
      changed();
    } catch (err) {
      if (err.status === 409) reload();
      setMergeError(err.message);
    } finally {
      setMergingKey(null);
    }
  }

  return <Box title="Dữ liệu đã trích xuất" icon="file" actions={<ImportStatus status={data.status} />}>
    {data.error && <Feedback>{issueLabel(printable(data.error))}</Feedback>}
    {processing && <Loading>Đang xử lý lô tài liệu…</Loading>}
    {editable && <p className="muted">Đối chiếu dữ liệu, sửa các dòng cần thiết rồi chọn những dòng bạn muốn xác nhận.</p>}
    {rowsVisible && <List key={data.revision} path={path + '/rows'} refresh={revision} empty="Không có dòng nào trong lô này.">
      {items => {
        const sourceRows = allRows.length ? allRows : items;
        const allSelectableIds = sourceRows.filter(row => !row.confirmed).map(row => row.rowId);
        const allSelected = allSelectableIds.length > 0 && allSelectableIds.every(rowId => selected.includes(rowId));
        const byId = new Map(items.map(r => [r.rowId, r]));
        return <Table label="Dữ liệu đã trích xuất"
          rowClassName={rowId => {
            const row = byId.get(rowId);
            return row && !row.confirmed && rowMissingFields(row).length > 0 ? 'row-incomplete' : undefined;
          }}
          head={[
            <label className="check-control"><input aria-label="Chọn tất cả" type="checkbox"
              disabled={!editable || !allSelectableIds.length} checked={allSelected}
              onChange={async event => {
                const checked = event.target.checked;
                const latestRows = allRows.length ? allRows : await fetchAllBatchRows(path);
                if (!allRows.length) setAllRows(latestRows);
                const targetIds = latestRows.filter(row => !row.confirmed).map(row => row.rowId);
                setSelected(checked ? targetIds : []);
              }} /> Chọn</label>,
            'Họ và tên', 'Số thửa / Tờ bản đồ', 'Diện tích dự kiến thu hồi', 'Văn bản / Nguồn công khai', '',
          ]} rows={items.map(row => [
            row.rowId,
            <label className="check-control"><input aria-label={'Chọn ' + (row.draftData?.fullName || row.rowId)} type="checkbox"
              disabled={!editable || row.confirmed} checked={selected.includes(row.rowId)}
              onChange={event => setSelected(values => event.target.checked ? [...values, row.rowId] : values.filter(value => value !== row.rowId))} /></label>,
            <div className="row-title"><strong>{row.draftData?.fullName || 'Chưa có họ tên'}</strong>
              <small>{autoIdentityKey(row)}</small></div>,
            formatParcelAndSheet(row.draftData) || null,
            row.draftData?.areaM2 ? row.draftData.areaM2 + ' m²' : null,
            row.draftData?.characteristics || '',
            <button type="button" className="text-button" onClick={() => setEdit({ row, revision: data.revision })}>{editable && !row.confirmed ? 'Sửa' : 'Xem chi tiết'}</button>,
          ])} />;
      }}
    </List>}
    {edit && <RowDialog row={edit.row} stale={edit.revision !== data.revision} editable={editable && edit.revision === data.revision} project={project} user={user} onClose={() => setEdit(null)} save={async values => {
      try {
        await api(path + '/rows/' + edit.row.rowId, { method: 'PATCH', body: { draftData: { ...edit.row.draftData, ...values }, revision: edit.revision } });
      } catch (error) {
        if (error.status === 409) {
          reload();
          throw new Error('Lô đã được cập nhật. Đóng và mở lại dòng để xem dữ liệu mới nhất.');
        }
        throw error;
      }
      setEdit(null); setCheckResult(null); changed();
    }} />}
    {editable && <div className="review-actions">
      <ActionForm label="Kiểm tra trùng lặp" variant="secondary" icon="search" run={runDuplicateAndCompletenessCheck} />
      <ActionForm label={'Xác nhận ' + selected.length + ' dòng đã chọn'} disabled={!selected.length} icon="check" run={async () => {
        const selection = JSON.stringify([data.revision, [...selected].sort()]);
        if (confirmAttempt.current?.selection !== selection) {
          confirmAttempt.current = { selection, key: crypto.randomUUID() };
        }
        try {
          await api(path + '/confirm', { method: 'POST', headers: { 'Idempotency-Key': confirmAttempt.current.key },
            body: { revision: data.revision, confirmedRowIds: selected } });
        } catch (error) {
          if (error.status === 409) changed();
          throw error;
        }
        confirmAttempt.current = null;
        setSelected([]); setEdit(null); setCheckResult(null); changed(); return false;
      }} />
    </div>}
    {mergeError && <Feedback>{mergeError}</Feedback>}
    {checkResult && <div className="page-stack">
      {checkResult.missingCount > 0 ? (
        <Feedback tone="error">{`Phát hiện ${checkResult.missingCount} / ${checkResult.totalChecked} dòng còn thiếu thông tin.`}</Feedback>
      ) : (!checkResult.duplicateGroups.length && !checkResult.issues.length) ? (
        <Feedback tone="success">{`Tất cả ${checkResult.totalChecked} dòng đều đầy đủ thông tin và không bị trùng lặp.`}</Feedback>
      ) : null}
      {checkResult.duplicateGroups.length > 0 && <div className="page-stack" aria-label="Danh sách trùng lặp">
        <strong>Danh sách trùng lặp ({checkResult.duplicateGroups.length} nhóm)</strong>
        {checkResult.duplicateGroups.map(group => <div className="duplicate-group" key={group.key}>
          <div>
            <strong>{group.label}</strong>
            <div><small>{group.rows.map(r => autoIdentityKey(r)).join(', ')} ({group.rows.length} dòng trùng)</small></div>
          </div>
          <button type="button" className="primary" disabled={mergingKey === group.key} onClick={() => mergeGroup(group)}>
            {mergingKey === group.key ? 'Đang hợp…' : 'Hợp'}
          </button>
        </div>)}
      </div>}
      {checkResult.issues.length > 0 && <ul className="validation-list" aria-label="Kết quả kiểm tra">
        {checkResult.issues.map((issue, index) =>
          <li key={issue.rowId + '-' + index}>{issue.name || 'Dòng chưa có họ tên'} · {issueLabel(issue.code)}</li>)}
      </ul>}
    </div>}
  </Box>;
}

export default function Imports({ projectId, project, user }) {
  const [id, setId] = useState(null);
  const [revision, reload] = useReducer(value => value + 1, 0);
  const uploadAttempt = useRef(null);
  const path = '/projects/' + projectId + '/imports';
  return <div className="page-stack">
    <Box title="Nhập tài liệu Word và Excel" icon="upload">
      <ActionForm reset className="upload-area" label="Tải lên và trích xuất" icon="upload" run={async values => {
        const body = new FormData();
        body.set('file', values.file);
        if (uploadAttempt.current?.file !== values.file || uploadAttempt.current?.projectId !== projectId) {
          uploadAttempt.current = { file: values.file, projectId, key: crypto.randomUUID() };
        }
        const batch = await api(path, { method: 'POST', body, headers: { 'Idempotency-Key': uploadAttempt.current.key } });
        uploadAttempt.current = null;
        setId(batch.batchId); reload(); return 'Đã nhận tệp. Lô đang được xử lý.';
      }}>
        <Field label="Tệp Word hoặc Excel" name="file" type="file" accept=".docx,.xlsx" required hint="Hỗ trợ DOCX, XLSX. Dung lượng tối đa 8 MB." />
      </ActionForm>
    </Box>
    {id && <Batch key={id} id={id} project={project} user={user} onChanged={reload} />}
    <Box title="Lịch sử các lô nhập" icon="file">
      <List path={path} refresh={revision} empty="Chưa có lô nhập nào của bạn trong dự án này.">
        {items => <Table label="Các lô nhập" head={['Tên tệp', 'Trạng thái', '']} rows={items.map(batch => [
          batch.batchId, <strong>{batch.originalName}</strong>, <ImportStatus status={batch.status} />,
          <button type="button" aria-pressed={id === batch.batchId} className="text-button" onClick={() => setId(batch.batchId)}>
            Mở lô <Icon name="chevron" size={16} /></button>,
        ])} />}
      </List>
    </Box>
  </div>;
}
