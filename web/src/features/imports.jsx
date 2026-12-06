import React, { useEffect, useReducer, useRef, useState } from 'react';
import { api } from '../api/client.js';
import { ActionForm, Badge, Box, Dialog, Feedback, Field, List, Loading, Pagination, SearchField, Segments, Table, useDetail } from '../components/ui.jsx';
import { Icon } from '../components/icons.jsx';

const fields = {
  fullName: 'Họ và tên', address: 'Địa chỉ', assignedEmployee: 'Nhân viên phụ trách',
  identityKey: 'Mã người dân nội bộ', projectName: 'Dự án thực hiện', processingStatus: 'Trạng thái xử lý',
  locality: 'Địa bàn thửa', mapSheet: 'Tờ bản đồ', parcelNo: 'Số hiệu thửa đất', areaM2: 'Diện tích (m²)',
  totalAreaM2: 'Tổng diện tích thửa (m²)', remainingAreaM2: 'Diện tích còn lại (m²)',
  landUse: 'Mục đích / Loại đất', crops: 'Hoa màu / Tài sản', characteristics: 'Đặc điểm / Văn bản',
};
const mappingTargets = [
  ['fullName', 'Họ và tên chủ sử dụng'],
  ['parcelNo', 'Số thửa đất'],
  ['mapSheet', 'Tờ bản đồ / Trích đo'],
  ['areaM2', 'Diện tích dự kiến thu hồi (m²)'],
  ['totalAreaM2', 'Tổng diện tích thửa (m²)'],
  ['remainingAreaM2', 'Diện tích còn lại (m²)'],
  ['landUse', 'Loại đất / Mục đích'],
  ['address', 'Địa chỉ (thôn/xóm)'],
  ['locality', 'Địa bàn'],
  ['characteristics', 'Ghi chú / Văn bản'],
  ['crops', 'Hoa màu / Kiểm đếm'],
  ['identityKey', 'Mã hồ sơ / Mã dân'],
];
const profileOptions = [
  ['AUTO', 'Tự động nhận diện'],
  ['PARCEL_SURVEY', 'Bảng thống kê thửa đất / trích đo'],
  ['OWNER_SUMMARY', 'Bảng tổng hợp theo chủ sử dụng'],
  ['ASSET_INVENTORY', 'Danh sách kiểm đếm tài sản, hoa màu'],
  ['WORKING_MINUTE', 'Biên bản làm việc / rà soát quy chủ'],
  ['GENERIC_TABLE', 'Bảng dữ liệu chung'],
];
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
  NOT_FOUND: 'Không tìm thấy đủ dữ liệu bắt buộc trong tài liệu gốc.',
  INVALID_FORMAT: 'Dữ liệu sai định dạng (giữ nguyên văn để rà soát).',
  UNREADABLE: 'Không đọc được hoặc không nhận dạng được ký tự.',
  CHAR_MISMATCH: 'Sai lệch ít nhất 1 ký tự so với bản gốc.',
  AI_UNAVAILABLE: 'Gemini AI không phản hồi; đã dùng bộ đọc tiêu chuẩn.',
  AI_REVIEW_REQUIRED: 'Cần đối chiếu gợi ý Gemini với dữ liệu gốc.',
};
const warningBadges = {
  PUBLIC_LAND: ['Đất công / UBND xã', 'info'],
  PARENT_CHILD_INHERITED: ['Kế thừa cha–con', 'neutral'],
  CO_OWNER_SPLIT: ['Tách đồng sử dụng', 'warning'],
  NEGATIVE_AREA: ['Diện tích âm', 'danger'],
  AREA_EXCEEDS_TOTAL: ['DT thu hồi > Tổng DT', 'warning'],
  POSSIBLE_ROW_SHIFT: ['Nghi lệch dòng gốc', 'danger'],
  NOT_FOUND: ['Thiếu dữ liệu gốc', 'danger'],
  INVALID_FORMAT: ['Sai định dạng', 'danger'],
  UNREADABLE: ['Không đọc được', 'danger'],
  CHAR_MISMATCH: ['Sai lệch ký tự (≥1 chữ)', 'danger'],
  AI_UNAVAILABLE: ['Đã fallback bộ đọc chuẩn', 'warning'],
  AI_PARSED: ['AI gợi ý · Cần rà soát', 'info'],
  AI_REVIEWED: ['Đã rà soát gợi ý AI', 'success'],
};
const STRICT_ERROR_CODES = new Set(['NOT_FOUND', 'INVALID_FORMAT', 'UNREADABLE', 'CHAR_MISMATCH', 'NEGATIVE_AREA']);
const MAX_IDENTITY_KEY_LENGTH = 200;
const PRESET_PREFIX = 'ptqd:import-preset:';
const pending = status => ['QUEUED', 'PROCESSING', 'CONFIRMING'].includes(status);
const issueLabel = code => issueMessages[code] ?? (code?.startsWith('MISSING_') ? 'Thiếu ' + (fields[code.slice(8)] ?? 'trường bắt buộc') : code);
const printable = value => typeof value === 'object' && value !== null ? Object.values(value).join(' · ') : value;

function defaultOptions() {
  return {
    decodeTcvn3: null,
    inheritParentChild: false,
    splitCoOwnersPlus: false,
    publicLandPolicy: 'KEEP',
    groupMultiParcelOwners: false,
    excludeProjectPortfolio: true,
    useAi: false,
    sheets: [],
  };
}

function sheetSignature(sheet) {
  return (sheet.columns ?? []).map(c => c.label.trim().toLowerCase()).filter(Boolean).join('|');
}

function loadPreset(sig) {
  if (!sig) return null;
  try {
    const raw = localStorage.getItem(PRESET_PREFIX + sig);
    return raw ? JSON.parse(raw) : null;
  } catch {
    return null;
  }
}

function savePreset(sig, sheetCfg, globalOpts) {
  if (!sig) return;
  try {
    localStorage.setItem(PRESET_PREFIX + sig, JSON.stringify({
      profile: sheetCfg.profile,
      headerRowIndex: sheetCfg.headerRowIndex,
      decodeTcvn3: sheetCfg.decodeTcvn3,
      columnMap: sheetCfg.columnMap,
      inheritParentChild: globalOpts.inheritParentChild,
      splitCoOwnersPlus: globalOpts.splitCoOwnersPlus,
      publicLandPolicy: globalOpts.publicLandPolicy,
      groupMultiParcelOwners: globalOpts.groupMultiParcelOwners,
    }));
  } catch { /* ignore storage quota */ }
}

function clearPreset(sig) {
  if (!sig) return;
  try { localStorage.removeItem(PRESET_PREFIX + sig); } catch {}
}

function rowWarnings(row) {
  const raw = row?.draftData?._warnings ?? '';
  const list = String(raw).split(',').map(s => s.trim()).filter(Boolean);
  if (row?.draftData?._aiParsed === 'true') {
    list.push(row.draftData._aiReviewed === 'true' ? 'AI_REVIEWED' : 'AI_PARSED');
  }
  return list;
}

function WarningBadges({ codes }) {
  if (!codes?.length) return null;
  return <div className="badge-row">
    {codes.map(code => {
      const [label, tone] = warningBadges[code] ?? [code, 'neutral'];
      return <Badge key={code} tone={tone}>{label}</Badge>;
    })}
  </div>;
}

function ImportStatus({ status }) {
  const [label, tone] = statuses[status] ?? [status, 'neutral'];
  return <Badge tone={tone}>{label}</Badge>;
}

function formatParcelAndSheet(draft) {
  if (draft?.parcelNo && draft?.mapSheet) return `Thửa ${draft.parcelNo}, tờ bản đồ ${draft.mapSheet}`;
  if (draft?.parcelNo) return `Thửa ${draft.parcelNo}`;
  return draft?.parcelAndSheet || '';
}

function normalizeAreaInput(text) {
  const raw = text.trim().replace(/\s*m[²2]\s*$/iu, '').trim();
  if (!raw) return '';
  if (raw.includes(',')) return raw.replaceAll('.', '').replace(',', '.');
  if (/^-?\d{1,3}(\.\d{3})+$/.test(raw)) return raw.replaceAll('.', '');
  return raw;
}

function autoIdentityKey(row) {
  return row.draftData?.identityKey ?? ('HS-' + row.rowId.slice(0, 8).toUpperCase());
}

function rowMissingFields(row) {
  const draft = row.draftData ?? {};
  const missing = [];
  if (!String(draft.fullName ?? '').trim()) missing.push('Họ tên chủ sử dụng đất');
  return missing;
}

function rowHasStrictErrors(row) {
  if (row?.confirmed) return false;
  if (rowMissingFields(row).length > 0) return true;
  const area = String(row.draftData?.areaM2 ?? '').trim();
  if (area && (!Number.isFinite(Number(area)) || Number(area) < 0)) return true;
  return rowWarnings(row).some(code => code === 'AI_PARSED' || STRICT_ERROR_CODES.has(code));
}

function rowIssueSummary(row) {
  const details = String(row?.draftData?._issueDetails ?? '').trim();
  if (details) return details;
  const missing = rowMissingFields(row);
  if (missing.length) return 'Thiếu: ' + missing.join(', ');
  return '';
}

function rawSourcePairs(rawData, sourceLocator) {
  if (!rawData || typeof rawData !== 'object') return [];
  const pairs = [];
  for (let c = 1; ; c++) {
    const key = 'column' + c;
    if (!(key in rawData)) break;
    const val = String(rawData[key] ?? '');
    const hdr = String(rawData[key + 'Header'] ?? '').trim();
    const loc = sourceLocator && typeof sourceLocator === 'object' ? String(sourceLocator[key] ?? '').trim() : '';
    if (val.trim()) pairs.push([hdr || `Cột ${c}`, val, loc]);
  }
  return pairs;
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
    const locality = String(draft.locality ?? '').trim().toLowerCase();
    const key = JSON.stringify([name, parcel, sheet, locality]);
    if (!name || !parcel || !sheet || rowHasStrictErrors(row)) continue;
    // Group only reviewed rows with the same name and parcel reference.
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

function RowDialog({ row, editable, stale, project, save, onClose }) {
  const generatedCode = autoIdentityKey(row);
  const [sourceReviewed, setSourceReviewed] = useState(row.draftData?._aiReviewed === 'true');
  const [values, setValues] = useState(() => ({
    identityKey: generatedCode,
    fullName: row.draftData?.fullName ?? '',
    projectName: project?.name ?? row.draftData?.projectName ?? '',
    parcelNo: row.draftData?.parcelNo ?? '',
    mapSheet: row.draftData?.mapSheet ?? '',
    areaM2: row.draftData?.areaM2 ?? '',
    totalAreaM2: row.draftData?.totalAreaM2 ?? '',
    remainingAreaM2: row.draftData?.remainingAreaM2 ?? '',
    landUse: row.draftData?.landUse ?? '',
    address: row.draftData?.address ?? '',
    locality: row.draftData?.locality ?? '',
    crops: row.draftData?.crops ?? '',
    characteristics: row.draftData?.characteristics ?? '',
  }));
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const canEdit = editable && !row.confirmed;
  const reviewable = rowWarnings(row).some(code =>
    ['AI_PARSED', 'AI_REVIEWED', 'CHAR_MISMATCH', 'UNREADABLE', 'INVALID_FORMAT', 'NEGATIVE_AREA'].includes(code));

  const detailFields = [
    ['identityKey', 'Mã hồ sơ'],
    ['fullName', 'Họ tên chủ sử dụng đất'],
    ['projectName', 'Dự án thực hiện'],
    ['parcelNo', 'Số thửa'],
    ['mapSheet', 'Tờ bản đồ'],
    ['areaM2', 'Diện tích dự kiến thu hồi'],
    ['totalAreaM2', 'Tổng diện tích thửa'],
    ['remainingAreaM2', 'Diện tích còn lại'],
    ['landUse', 'Loại đất / Mục đích'],
    ['address', 'Địa chỉ'],
    ['locality', 'Địa bàn / Thôn'],
    ['crops', 'Hoa màu / Tài sản'],
    ['characteristics', 'Văn bản / Nguồn công khai'],
  ];

  async function handleSubmit(event) {
    event.preventDefault();
    if (!canEdit || busy) return;
    setBusy(true);
    setError(null);
    try {
      const draft = {
        ...Object.fromEntries(Object.entries(values).map(([key, value]) => [key, String(value).trim()])),
        areaM2: values.areaM2 === (row.draftData?.areaM2 ?? '')
          ? String(values.areaM2) : normalizeAreaInput(String(values.areaM2)),
        totalAreaM2: values.totalAreaM2 === (row.draftData?.totalAreaM2 ?? '')
          ? String(values.totalAreaM2) : normalizeAreaInput(String(values.totalAreaM2)),
        remainingAreaM2: values.remainingAreaM2 === (row.draftData?.remainingAreaM2 ?? '')
          ? String(values.remainingAreaM2) : normalizeAreaInput(String(values.remainingAreaM2)),
      };
      if (draft.identityKey.length > MAX_IDENTITY_KEY_LENGTH || /[\x00-\x1f\x7f-\x9f]/.test(draft.identityKey)) {
        throw new Error('Mã hồ sơ dài tối đa 200 ký tự và không chứa ký tự điều khiển.');
      }
      draft.parcelAndSheet = formatParcelAndSheet(draft);
      await save(draft, sourceReviewed);
    } catch (err) {
      setError(err.message);
    } finally {
      setBusy(false);
    }
  }

  const sourcePairs = rawSourcePairs(row.rawData, row.sourceLocator);
  const issueDetails = row.draftData?._issueDetails;

  return <Dialog title={row.draftData?.fullName || 'Chi tiết người dân'} className="wide-dialog" onClose={onClose}>
    {stale && <Feedback>Lô đã thay đổi. Đóng và mở lại dòng để xem phiên bản mới.</Feedback>}
    <WarningBadges codes={rowWarnings(row)} />
    {issueDetails && <Feedback tone="error">{issueDetails}</Feedback>}
    {sourcePairs.length > 0 && <div className="detail-block">
      <strong>Đối chiếu dữ liệu gốc trong tài liệu</strong>
      <div className="raw-source-list">
        {sourcePairs.map(([label, val, loc], idx) => <div key={idx}>
          <small><strong>{label}{loc ? ` (${loc})` : ''}:</strong> {val}</small>
        </div>)}
      </div>
    </div>}
    <form className="detail-edit-form" onSubmit={handleSubmit}>
      <div className="table-scroll">
        <table className="detail-edit-table" aria-label="Chi tiết người dân">
          <thead><tr><th scope="col">Trường</th><th scope="col">Thông tin trích xuất / chỉnh sửa</th></tr></thead>
          <tbody>
            {detailFields.map(([key, label]) => <tr key={key}>
              <td><label htmlFor={'row-field-' + key}>{label}</label></td>
              <td>
                <input id={'row-field-' + key} type="text"
                  readOnly={key === 'projectName' || !canEdit}
                  disabled={busy}
                  aria-label={label}
                  inputMode={key.endsWith('M2') ? 'decimal' : undefined}
                  value={values[key]}
                  onChange={event => {
                    setSourceReviewed(false);
                    setValues(prev => ({ ...prev, [key]: event.target.value }));
                  }} />
              </td>
            </tr>)}
          </tbody>
        </table>
      </div>
      {error && <Feedback>{error}</Feedback>}
      {canEdit && reviewable && <label className="check-control">
        <input type="checkbox" checked={sourceReviewed} disabled={busy} onChange={event => setSourceReviewed(event.target.checked)} />
        Tôi đã đối chiếu các trường có cảnh báo hoặc gợi ý AI với tài liệu gốc.
      </label>}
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

function FilteredRows({ items, children }) {
  const [page, setPage] = useState(0);
  const pageSize = 10;
  const lastPage = Math.max(0, Math.ceil(items.length / pageSize) - 1);
  useEffect(() => {
    if (page > lastPage) setPage(lastPage);
  }, [lastPage, page]);
  const currentPage = Math.min(page, lastPage);
  const start = currentPage * pageSize;
  return <>
    {items.length ? children(items.slice(start, start + pageSize)) : <p className="muted">Không có dòng nào khớp bộ lọc này.</p>}
    <Pagination page={currentPage} pageSize={pageSize} total={items.length} hasNext={currentPage < lastPage} onPageChange={setPage} />
  </>;
}

function Batch({ id, onChanged, project }) {
  const [revision, reload] = useReducer(value => value + 1, 0);
  const [localRevision, setLocalRevision] = useState(null);
  const [edit, setEdit] = useState(null);
  const [selected, setSelected] = useState([]);
  const [checkResult, setCheckResult] = useState(null);
  const [allRows, setAllRows] = useState([]);
  const [allRowsError, setAllRowsError] = useState(null);
  const [rowFilter, setRowFilter] = useState('ALL');
  const [rowSearch, setRowSearch] = useState('');
  const [mergingKey, setMergingKey] = useState(null);
  const [mergeError, setMergeError] = useState(null);
  const previousStatus = useRef(null);
  const confirmAttempt = useRef(null);
  const rowListRef = useRef(null);
  const path = '/imports/' + id;
  const { data, error, updating } = useDetail(path, revision);
  const currentRevision = Math.max(data?.revision ?? 0, localRevision ?? 0);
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
    setLocalRevision(null);
  }, [data?.revision]);

  useEffect(() => {
    if (!data || !['REVIEW', 'CONFIRMED'].includes(data.status)) return;
    let active = true;
    setAllRowsError(null);
    fetchAllBatchRows(path).then(rows => {
      if (active) setAllRows(rows);
    }).catch(error => { if (active) setAllRowsError(error.message); });
    return () => { active = false; };
  }, [path, data?.status, data?.revision, revision]);

  function changed() { reload(); onChanged(); }
  if (error) return <Feedback retry={reload}>{error.message}</Feedback>;
  if (!data) return <Loading>Đang tải lô tài liệu…</Loading>;
  const editable = data.status === 'REVIEW' && !processing && !updating;
  const rowsVisible = ['REVIEW', 'CONFIRMING', 'CONFIRMED'].includes(data.status);

  async function runDuplicateAndCompletenessCheck() {
    const rows = await fetchAllBatchRows(path);
    setAllRows(rows);
    const unconfirmed = rows.filter(row => !row.confirmed);
    const missingRows = unconfirmed.filter(row => rowHasStrictErrors(row));
    const duplicateGroups = findDuplicateGroups(rows);
    const backendValidation = await api(path + '/validate', { method: 'POST', body: { revision: currentRevision } });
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
      const merged = await api(path + '/merge', {
        method: 'POST',
        body: { revision: currentRevision, rowIds: group.rows.map(row => row.rowId) },
      });
      setCheckResult(null);
      if (merged?.revision != null) setLocalRevision(merged.revision);
      const removedIds = new Set(group.rows.slice(1).map(r => r.rowId));
      rowListRef.current?.reload();
      setSelected(prev => prev.filter(id => !removedIds.has(id)));
      setAllRows(prev => prev.filter(r => !removedIds.has(r.rowId)));
      const refreshedRows = await fetchAllBatchRows(path);
      setAllRows(refreshedRows);
    } catch (err) {
      if (err.status === 409) reload();
      setMergeError(err.message);
    } finally {
      setMergingKey(null);
    }
  }

  const missingCount = allRows.filter(row => rowHasStrictErrors(row)).length;
  const warningCount = allRows.filter(row => rowWarnings(row).length > 0).length;
  const aiCount = allRows.filter(row => row.draftData?._aiParsed === 'true').length;
  const publicCount = allRows.filter(row => row.draftData?._publicLand === 'true').length;
  const validUnconfirmedIds = allRows.filter(row => !row.confirmed && !rowHasStrictErrors(row)).map(row => row.rowId);
  const selectedById = new Map(allRows.map(r => [r.rowId, r]));
  const selectedStrictErrorIds = selected.filter(rowId => {
    const r = selectedById.get(rowId);
    return r && rowHasStrictErrors(r);
  });

  function renderRowsTable(items) {
    const sourceRows = allRows.length ? allRows : items;
    const allSelectableIds = sourceRows.filter(row => !row.confirmed && !rowHasStrictErrors(row)).map(row => row.rowId);
    const allSelected = allSelectableIds.length > 0 && allSelectableIds.every(rowId => selected.includes(rowId));
    const byId = new Map(items.map(r => [r.rowId, r]));
    return <Table label="Dữ liệu đã trích xuất"
      rowClassName={rowId => {
        const row = byId.get(rowId);
        return row && rowHasStrictErrors(row) ? 'row-incomplete' : undefined;
      }}
      head={[
        <label className="check-control"><input aria-label={allRows.length ? 'Chọn tất cả dòng hợp lệ trong lô' : 'Chọn các dòng hợp lệ trên trang này'} type="checkbox"
          disabled={!editable || !allSelectableIds.length} checked={allSelected}
          onChange={event => setSelected(event.target.checked ? allSelectableIds : [])} /> Chọn</label>,
        'Họ và tên', 'Số thửa / Tờ bản đồ', 'Diện tích dự kiến thu hồi', 'Văn bản / Nguồn công khai', '',
      ]} rows={items.map(row => {
        const issueSummary = rowIssueSummary(row);
        return [
          row.rowId,
          <label className="check-control"><input aria-label={'Chọn ' + (row.draftData?.fullName || row.rowId)} type="checkbox"
            disabled={!editable || row.confirmed || rowHasStrictErrors(row)} checked={selected.includes(row.rowId)}
            onChange={event => setSelected(values => event.target.checked ? [...values, row.rowId] : values.filter(value => value !== row.rowId))} /></label>,
          <div className="row-title">
            <strong>{row.draftData?.fullName || 'Chưa có họ tên'}</strong>
            <small>{[autoIdentityKey(row), row.draftData?.locality || row.draftData?.address, row.draftData?.landUse].filter(Boolean).join(' · ')}</small>
            <WarningBadges codes={rowWarnings(row)} />
            {issueSummary && <small className="row-issue-detail">{issueSummary}</small>}
          </div>,
          formatParcelAndSheet(row.draftData) || null,
          row.draftData?.areaM2 ? (Number.isNaN(Number(row.draftData.areaM2)) ? row.draftData.areaM2 : row.draftData.areaM2 + ' m²') : null,
          row.draftData?.characteristics || '',
          <button type="button" className="text-button" onClick={() => setEdit({ row, revision: currentRevision })}>{editable && !row.confirmed ? 'Sửa' : 'Xem chi tiết'}</button>,
        ];
      })} />;
  }

  const term = rowSearch.trim().toLocaleLowerCase('vi');
  const matchesCategory = {
    ALL: () => true,
    MISSING: rowHasStrictErrors,
    WARNINGS: row => rowWarnings(row).length > 0,
    AI: row => row.draftData?._aiParsed === 'true',
    PUBLIC: row => row.draftData?._publicLand === 'true',
  };
  const filteredItems = rowFilter !== 'ALL' || term
    ? allRows.filter(row => matchesCategory[rowFilter](row) && [
      row.draftData?.fullName, autoIdentityKey(row), row.draftData?.locality, row.draftData?.address,
    ].some(value => String(value ?? '').toLocaleLowerCase('vi').includes(term)))
    : null;

  return <Box title="Dữ liệu đã trích xuất" icon="file" actions={<ImportStatus status={data.status} />}>
    {data.error && <Feedback>{issueLabel(printable(data.error))}</Feedback>}
    {processing && <Loading>Đang xử lý lô tài liệu…</Loading>}
    {editable && <p className="muted">Đối chiếu với dữ liệu gốc, chỉnh sửa các dòng bị thiếu/sai định dạng rồi chọn các dòng hợp lệ (một phần hoặc toàn bộ) để xác nhận.</p>}
    {rowsVisible && allRowsError && <Feedback retry={reload}>
      Không thể tải số liệu tổng hợp của lô. {allRowsError}
    </Feedback>}
    {rowsVisible && <div className="filter-bar import-row-filters">
      <SearchField label="Tìm dòng nhập" value={rowSearch} onChange={setRowSearch} />
      {(rowFilter !== 'ALL' || missingCount > 0 || warningCount > 0 || aiCount > 0 || publicCount > 0) && (
        <Segments label="Lọc dòng trích xuất" active={rowFilter} onChange={setRowFilter} items={[
          ['ALL', `Tất cả (${allRows.length})`],
          ...(missingCount > 0 || rowFilter === 'MISSING' ? [['MISSING', `Cần xử lý lỗi (${missingCount})`]] : []),
          ...(warningCount > 0 || rowFilter === 'WARNINGS' ? [['WARNINGS', `Có cảnh báo (${warningCount})`]] : []),
          ...(aiCount > 0 || rowFilter === 'AI' ? [['AI', `AI gợi ý (${aiCount})`]] : []),
          ...(publicCount > 0 || rowFilter === 'PUBLIC' ? [['PUBLIC', `Đất công (${publicCount})`]] : []),
        ]} />
      )}
    </div>}
    {rowsVisible && (filteredItems
      ? <FilteredRows key={JSON.stringify([rowFilter, term])} items={filteredItems}>{renderRowsTable}</FilteredRows>
      : <List listRef={rowListRef} path={path + '/rows'} refresh={revision} empty="Không có dòng nào trong lô này.">
          {items => renderRowsTable(items)}
        </List>)}
    {edit && <RowDialog row={edit.row} stale={edit.revision !== currentRevision} editable={editable && edit.revision === currentRevision} project={project} onClose={() => setEdit(null)} save={async (values, sourceReviewed) => {
      let updated;
      try {
        updated = await api(path + '/rows/' + edit.row.rowId, { method: 'PATCH', body: { draftData: values, revision: edit.revision, sourceReviewed } });
      } catch (error) {
        if (error.status === 409) {
          reload();
          throw new Error('Lô đã được cập nhật. Đóng và mở lại dòng để xem dữ liệu mới nhất.');
        }
        throw error;
      }
      const nextDraft = updated?.draftData ?? { ...edit.row.draftData, ...values };
      const targetId = edit.row.rowId;
      if (updated?.revision != null) setLocalRevision(updated.revision);
      rowListRef.current?.updateItems(items => items.map(r => r.rowId === targetId
        ? { ...r, draftData: nextDraft, validation: updated?.validation ?? [] }
        : r));
      setAllRows(prev => prev.map(r => r.rowId === targetId
        ? { ...r, draftData: nextDraft, validation: updated?.validation ?? [] }
        : r));
      setEdit(null); setCheckResult(null);
      changed();
    }} />}
    {editable && selectedStrictErrorIds.length > 0 && (
      <Feedback tone="error">
        Đang chọn {selectedStrictErrorIds.length} dòng còn lỗi bắt buộc xử lý (thiếu trường, sai định dạng hoặc sai lệch ký tự). Vui lòng bấm &ldquo;Đối chiếu &amp; Sửa&rdquo; hoặc bỏ chọn các dòng lỗi trước khi xác nhận.
        {' '}
        <button type="button" onClick={() => setSelected(prev => prev.filter(id => !selectedStrictErrorIds.includes(id)))}>
          Bỏ chọn dòng lỗi
        </button>
      </Feedback>
    )}
    {editable && <div className="review-actions">
      {validUnconfirmedIds.length > 0 && validUnconfirmedIds.length < allRows.filter(r => !r.confirmed).length && (
        <button type="button" onClick={() => setSelected(validUnconfirmedIds)}>
          <Icon name="check" size={17} />Chọn {validUnconfirmedIds.length} dòng hợp lệ
        </button>
      )}
      <ActionForm label="Kiểm tra trước khi nhập" variant="secondary" icon="search" run={runDuplicateAndCompletenessCheck} />
      <ActionForm label={'Xác nhận ' + selected.length + ' dòng đã chọn'} disabled={!selected.length || selectedStrictErrorIds.length > 0} icon="check" run={async () => {
        const selection = JSON.stringify([currentRevision, [...selected].sort()]);
        if (confirmAttempt.current?.selection !== selection) {
          confirmAttempt.current = { selection, key: crypto.randomUUID() };
        }
        try {
          await api(path + '/confirm', { method: 'POST', headers: { 'Idempotency-Key': confirmAttempt.current.key },
            body: { revision: currentRevision, confirmedRowIds: selected } });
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
        <Feedback tone="error">{`Phát hiện ${checkResult.missingCount} / ${checkResult.totalChecked} dòng còn thiếu thông tin hoặc lỗi định dạng cần chỉnh sửa.`}</Feedback>
      ) : (!checkResult.duplicateGroups.length && !checkResult.issues.length) ? (
        <Feedback tone="success">{`Tất cả ${checkResult.totalChecked} dòng chưa xác nhận đều hợp lệ và không bị trùng lặp.`}</Feedback>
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

function InspectWizard({ inspection, options, busy, presetNotice, onChangeOptions, onSavePreset, onClearPreset }) {
  const sheets = inspection?.sheets ?? [];
  const [activeIdx, setActiveIdx] = useState(0);
  const currentSheet = sheets[activeIdx] ?? sheets[0];
  if (!currentSheet) return null;

  const sheetCfg = options.sheets.find(s => s.sheetIndex === currentSheet.sheetIndex) ?? {
    sheetIndex: currentSheet.sheetIndex,
    sheetName: currentSheet.sheetName,
    selected: currentSheet.recommendedSelected,
    profile: 'AUTO',
    headerRowIndex: currentSheet.headerRowIndex,
    decodeTcvn3: currentSheet.tcvn3Detected,
    columnMap: { ...currentSheet.mapping },
  };

  function updateSheet(patch) {
    const nextSheet = { ...sheetCfg, ...patch };
    const others = options.sheets.filter(s => s.sheetIndex !== currentSheet.sheetIndex);
    onChangeOptions({ ...options, sheets: [...others, nextSheet] });
  }

  function updateColMapping(fieldKey, colValue) {
    const nextMap = { ...(sheetCfg.columnMap ?? currentSheet.mapping ?? {}) };
    if (colValue === '') {
      nextMap[fieldKey] = -1;
    } else {
      nextMap[fieldKey] = Number(colValue);
    }
    updateSheet({ columnMap: nextMap });
  }

  const effectiveSelected = sheetCfg.selected ?? currentSheet.recommendedSelected;
  const effectiveDecodeTcvn3 = sheetCfg.decodeTcvn3 ?? currentSheet.tcvn3Detected;
  const hasSavedPreset = Boolean(loadPreset(sheetSignature(currentSheet)));
  const hasAnySelectedSheet = sheets.some(s => {
    const cfg = options.sheets.find(c => c.sheetIndex === s.sheetIndex);
    return cfg?.selected ?? s.recommendedSelected;
  });

  return <div className="inspect-panel" aria-label="Xem trước và ánh xạ cột">
    <div className="inspect-sheet-head">
      <div>
        <strong>Trình hướng dẫn nhập hồ sơ · Phân tích tệp ({inspection.fileType})</strong>
        <div><small>Phát hiện {sheets.length} bảng/sheet. Kiểm tra dòng tiêu đề, ánh xạ cột và bản xem trước trước khi trích xuất.</small></div>
      </div>
      {busy && <span className="muted"><span className="spinner" aria-hidden="true" /> Đang cập nhật xem trước…</span>}
    </div>
    {presetNotice && <Feedback tone="success">{presetNotice}</Feedback>}
    {!hasAnySelectedSheet && <Feedback>Không có bảng/sheet nào đang được chọn để nhập danh sách người dân (ví dụ: bảng danh mục dự án hoặc bảng tổng hợp). Bạn có thể tích chọn bảng bên dưới nếu muốn nhập thủ công.</Feedback>}

    <div className="inspect-options">
      <label className="check-control">
        <input type="checkbox" checked={options.inheritParentChild}
          onChange={e => onChangeOptions({ ...options, inheritParentChild: e.target.checked })} />
        Kế thừa dòng cha–con (đồng sử dụng / nhiều thửa)
      </label>
      <label className="check-control">
        <input type="checkbox" checked={options.groupMultiParcelOwners}
          onChange={e => onChangeOptions({ ...options, groupMultiParcelOwners: e.target.checked })} />
        Gom nhiều thửa của cùng chủ sử dụng vào 1 hồ sơ
      </label>
      <label className="check-control">
        <input type="checkbox" checked={options.splitCoOwnersPlus}
          onChange={e => onChangeOptions({ ...options, splitCoOwnersPlus: e.target.checked })} />
        Tách chủ đồng sử dụng nối bằng dấu &ldquo;+&rdquo;
      </label>
      <label className="field">
        <span>Thửa đất công (UBND xã / DGT / DTL)</span>
        <select value={options.publicLandPolicy}
          onChange={e => onChangeOptions({ ...options, publicLandPolicy: e.target.value })}>
          <option value="KEEP">Giữ lại và gắn nhãn để soát</option>
          <option value="SKIP">Tự động bỏ qua khi trích xuất</option>
        </select>
      </label>
    </div>

    <div className="inspect-ai-bar">
      <label className="check-control">
        <input
          type="checkbox"
          disabled={!inspection.aiAvailable}
          checked={Boolean(options.useAi && inspection.aiAvailable)}
          onChange={e => onChangeOptions({ ...options, useAi: e.target.checked })}
        />
        <Icon name="sparkles" size={17} />
        <span>
          <strong>Hỗ trợ Gemini AI bóc tách &amp; gợi ý ánh xạ cột (tùy chọn)</strong>
        </span>
      </label>
      <Badge tone={inspection.aiAvailable ? (options.useAi ? 'success' : 'info') : 'neutral'}>
        {inspection.aiAvailable
          ? (options.useAi ? 'Đang bật cho lần nhập này' : 'Sẵn sàng · Đang tắt')
          : 'Chưa cấu hình API Key · Dùng bộ đọc chuẩn'}
      </Badge>
      <small className="inspect-ai-note">
        {inspection.aiAvailable
          ? 'Chỉ bật khi bạn được phép chuyển dữ liệu. Gemini có thể nhận tiêu đề, dòng mẫu, các dòng cần trích xuất và đoạn văn Word, kể cả dữ liệu cá nhân. Hãy rà soát mọi gợi ý trước khi xác nhận.'
          : 'Hệ thống đang nhập hồ sơ bằng bộ đọc tiêu chuẩn (Apache POI / CSV), không gửi dữ liệu ra dịch vụ bên ngoài.'}
      </small>
    </div>

    {sheets.length > 1 && <Segments label="Chọn bảng để cấu hình" active={String(currentSheet.sheetIndex)}
      onChange={val => setActiveIdx(sheets.findIndex(s => String(s.sheetIndex) === val))}
      items={sheets.map(s => [String(s.sheetIndex), `${s.sheetName} (${s.stats.totalCandidateRows})`])} />}

    <div className="inspect-sheet">
      <div className="inspect-sheet-head">
        <div className="inline">
          <label className="check-control">
            <input type="checkbox" checked={effectiveSelected}
              onChange={e => updateSheet({ selected: e.target.checked })} />
            <strong>Nhập bảng &ldquo;{currentSheet.sheetName}&rdquo;</strong>
          </label>
          <Badge tone={effectiveSelected ? 'success' : 'neutral'}>{currentSheet.profileLabel}</Badge>
          {currentSheet.headerRowsCount > 1 && (
            <Badge tone="info">{`Tiêu đề nhiều tầng (${currentSheet.headerRowsCount} dòng, dữ liệu từ dòng ${currentSheet.dataStartRowIndex})`}</Badge>
          )}
        </div>
        <div className="inline">
          <label className="check-control">
            <input type="checkbox" checked={effectiveDecodeTcvn3}
              onChange={e => updateSheet({ decodeTcvn3: e.target.checked })} />
            Chuyển mã TCVN3 → Unicode {currentSheet.tcvn3Detected ? '(tự phát hiện)' : ''}
          </label>
          <button type="button" onClick={() => onSavePreset(currentSheet, sheetCfg)}>
            <Icon name="sliders" size={16} />Lưu mẫu ánh xạ
          </button>
          {hasSavedPreset && (
            <button type="button" className="text-button" onClick={() => onClearPreset(currentSheet)}>
              Xóa mẫu đã lưu
            </button>
          )}
        </div>
      </div>

      {currentSheet.sheetWarnings?.length > 0 && <ul className="validation-list">
        {currentSheet.sheetWarnings.map((w, i) => <li key={i}>{w}</li>)}
      </ul>}

      <div className="inspect-grid">
        <label className="field">
          <span>Mẫu bảng</span>
          <select value={sheetCfg.profile ?? 'AUTO'} onChange={e => updateSheet({ profile: e.target.value })}>
            {profileOptions.map(([val, text]) => <option key={val} value={val}>{text}</option>)}
          </select>
        </label>
        <label className="field">
          <span>Dòng tiêu đề cột (Header)</span>
          <input type="number" min={1} max={100} value={sheetCfg.headerRowIndex ?? currentSheet.headerRowIndex}
            onChange={e => {
              const n = Number(e.target.value);
              if (Number.isFinite(n) && n >= 1) updateSheet({ headerRowIndex: n });
            }} />
        </label>
        {mappingTargets.map(([key, label]) => {
          const val = sheetCfg.columnMap?.[key] ?? currentSheet.mapping?.[key];
          return <label className="field" key={key}>
            <span>{label}</span>
            <select value={val == null || val < 0 ? '' : String(val)} onChange={e => updateColMapping(key, e.target.value)}>
              <option value="">— Không dùng —</option>
              {(currentSheet.columns ?? []).map(col => (
                <option key={col.colIndex} value={String(col.colIndex)}>
                  {col.colLetter}: {col.label || '(trống)'}
                </option>
              ))}
            </select>
          </label>;
        })}
      </div>

      {currentSheet.previewRows?.length > 0 && <Table
        label="Xem trước dữ liệu trích xuất"
        rowClassName={rowId => {
          const pr = currentSheet.previewRows.find(item => item.rowNumber === rowId);
          const codes = [...(pr?.warnings ?? [])];
          return codes.some(w => STRICT_ERROR_CODES.has(w)) ? 'row-incomplete' : undefined;
        }}
        head={['Dòng nguồn', 'Họ và tên', 'Thửa / Tờ', 'DT thu hồi (m²)', 'Loại đất', 'Địa chỉ / Thôn', 'Trạng thái / Cảnh báo']}
        rows={currentSheet.previewRows.map(pr => {
          const codes = [...(pr.warnings ?? [])];
          if (pr.values?._aiParsed === 'true' && !codes.includes('AI_PARSED')) codes.push('AI_PARSED');
          return [
            pr.rowNumber,
            pr.rowNumber,
            pr.values?.fullName || '—',
            formatParcelAndSheet(pr.values) || '—',
            pr.values?.areaM2 || '—',
            pr.values?.landUse || '—',
            pr.values?.address || pr.values?.locality || '—',
            <div>
              <WarningBadges codes={codes} />
              {pr.values?._issueDetails && <small className="row-issue-detail">{pr.values._issueDetails}</small>}
            </div>,
          ];
        })}
      />}
    </div>
  </div>;
}

export default function Imports({ projectId, project }) {
  const [id, setId] = useState(null);
  const [revision, reload] = useReducer(value => value + 1, 0);
  const [selectedFile, setSelectedFile] = useState(null);
  const [options, setOptions] = useState(defaultOptions);
  const [inspection, setInspection] = useState(null);
  const [inspectBusy, setInspectBusy] = useState(false);
  const [inspectError, setInspectError] = useState(null);
  const [presetNotice, setPresetNotice] = useState(null);
  const uploadAttempt = useRef(null);
  const inspectSeq = useRef(0);
  const inspectTimer = useRef(null);
  useEffect(() => () => {
    clearTimeout(inspectTimer.current);
    inspectSeq.current++;
  }, []);
  const path = '/projects/' + projectId + '/imports';

  async function runInspect(file, nextOptions, applyPresets = false) {
    if (!file) return;
    const seq = ++inspectSeq.current;
    setInspectBusy(true);
    setInspectError(null);
    try {
      const form = new FormData();
      form.set('file', file);
      if (nextOptions) form.set('options', JSON.stringify(nextOptions));
      const result = await api(path + '/inspect', { method: 'POST', body: form });
      if (seq !== inspectSeq.current) return;

      if (applyPresets && result?.sheets?.length) {
        const matchedSheets = [];
        let mergedGlobal = { ...nextOptions };
        let appliedAny = false;
        for (const sh of result.sheets) {
          const preset = loadPreset(sheetSignature(sh));
          if (preset) {
            appliedAny = true;
            matchedSheets.push({
              sheetIndex: sh.sheetIndex,
              sheetName: sh.sheetName,
              selected: sh.recommendedSelected,
              profile: preset.profile ?? 'AUTO',
              headerRowIndex: preset.headerRowIndex ?? sh.headerRowIndex,
              decodeTcvn3: preset.decodeTcvn3 ?? sh.tcvn3Detected,
              columnMap: preset.columnMap ?? sh.mapping,
            });
            mergedGlobal = {
              ...mergedGlobal,
              inheritParentChild: preset.inheritParentChild ?? mergedGlobal.inheritParentChild,
              splitCoOwnersPlus: preset.splitCoOwnersPlus ?? mergedGlobal.splitCoOwnersPlus,
              publicLandPolicy: preset.publicLandPolicy ?? mergedGlobal.publicLandPolicy,
              groupMultiParcelOwners: preset.groupMultiParcelOwners ?? mergedGlobal.groupMultiParcelOwners,
            };
          }
        }
        if (appliedAny) {
          const withPreset = { ...mergedGlobal, sheets: matchedSheets };
          setOptions(withPreset);
          setPresetNotice('Đã tự động áp dụng mẫu ánh xạ cột đã lưu cho cấu trúc bảng này.');
          await runInspect(file, withPreset, false);
          return;
        }
      }
      setInspection(result);
    } catch (err) {
      if (seq === inspectSeq.current) {
        setInspectError(err.message);
        setInspection(null);
      }
    } finally {
      if (seq === inspectSeq.current) setInspectBusy(false);
    }
  }

  function handleFileChange(event) {
    const file = event.target.files?.[0] ?? null;
    const fresh = defaultOptions();
    clearTimeout(inspectTimer.current);
    inspectSeq.current++;
    setInspectBusy(false);
    setSelectedFile(file);
    setOptions(fresh);
    setInspection(null);
    setInspectError(null);
    setPresetNotice(null);
    if (file) {
      runInspect(file, fresh, true);
    }
  }

  function scheduleInspect(nextOptions) {
    clearTimeout(inspectTimer.current);
    inspectSeq.current++;
    setInspectBusy(true);
    inspectTimer.current = setTimeout(() => runInspect(selectedFile, nextOptions), 300);
  }

  function handleOptionsChange(nextOptions) {
    setOptions(nextOptions);
    setPresetNotice(null);
    scheduleInspect(nextOptions);
  }

  function handleSavePreset(sheet, sheetCfg) {
    savePreset(sheetSignature(sheet), sheetCfg, options);
    setPresetNotice(`Đã lưu mẫu ánh xạ cho bảng "${sheet.sheetName}". Lần sau tải tệp cùng cấu trúc sẽ tự động áp dụng.`);
  }

  function handleClearPreset(sheet) {
    clearPreset(sheetSignature(sheet));
    const resetSheets = options.sheets.filter(s => s.sheetIndex !== sheet.sheetIndex);
    const nextOptions = { ...options, sheets: resetSheets };
    setOptions(nextOptions);
    setPresetNotice(`Đã xóa mẫu ánh xạ đã lưu của bảng "${sheet.sheetName}".`);
    scheduleInspect(nextOptions);
  }

  const noSheetSelected = inspection && !inspection.sheets.some(sheet =>
    options.sheets.find(cfg => cfg.sheetIndex === sheet.sheetIndex)?.selected ?? sheet.recommendedSelected);

  return <div className="page-stack">
    <Box title="Nhập tài liệu hồ sơ (Excel, Word, CSV)" icon="upload">
      <ActionForm reset className="upload-area" label="Tải lên và trích xuất" icon="upload"
        disabled={!selectedFile || inspectBusy || noSheetSelected} run={async () => {
        const body = new FormData();
        body.set('file', selectedFile);
        const optionsJson = inspection ? JSON.stringify(options) : '';
        if (optionsJson) body.set('options', optionsJson);
        if (uploadAttempt.current?.file !== selectedFile
          || uploadAttempt.current?.projectId !== projectId
          || uploadAttempt.current?.optionsJson !== optionsJson) {
          uploadAttempt.current = { file: selectedFile, projectId, optionsJson, key: crypto.randomUUID() };
        }
        const batch = await api(path, { method: 'POST', body, headers: { 'Idempotency-Key': uploadAttempt.current.key } });
        uploadAttempt.current = null;
        setSelectedFile(null);
        setInspection(null);
        setInspectError(null);
        setPresetNotice(null);
        setId(batch.batchId); reload(); return 'Đã nhận tệp. Lô đang được xử lý.';
      }}>
        <Field label="Tệp Excel, Word hoặc CSV" name="file" type="file" accept=".docx,.xlsx,.xls,.csv" required
          onChange={handleFileChange}
          hint="Hỗ trợ XLSX, XLS, DOCX, CSV (nhận diện tiêu đề nhiều tầng, font TCVN3 và thửa đồng sử dụng). Dung lượng tối đa 8 MB." />
        {inspectError && <Feedback retry={() => runInspect(selectedFile, options)}>
          {inspectError} Bấm thử lại để khôi phục bản xem trước. Nếu tải lên ngay, hệ thống dùng bộ đọc chuẩn và cấu hình mặc định.
        </Feedback>}
        {inspectBusy && !inspection && <Loading>Đang phân tích cấu trúc tệp và kiểm tra bảng mã…</Loading>}
        {inspection && <InspectWizard
          key={selectedFile ? `${selectedFile.name}:${selectedFile.size}:${selectedFile.lastModified}` : inspection.fileName}
          inspection={inspection} options={options} busy={inspectBusy}
          presetNotice={presetNotice} onChangeOptions={handleOptionsChange}
          onSavePreset={handleSavePreset} onClearPreset={handleClearPreset} />}
      </ActionForm>
    </Box>
    {id && <Batch key={id} id={id} project={project} onChanged={reload} />}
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
