import React, { useEffect, useId, useImperativeHandle, useRef, useState } from 'react';
import { api, params } from '../api/client.js';
import { Icon } from './icons.jsx';

export const roles = { DIRECTOR: 'Giám đốc', EMPLOYEE: 'Nhân viên', ADMIN: 'Quản trị hệ thống' };
export const scheduleLabels = { NONE: 'Chưa có lịch', DRAFT: 'Bản nháp', SUBMITTED: 'Chờ duyệt', APPROVED: 'Đã duyệt', REJECTED: 'Bị từ chối', SUPERSEDED: 'Đã thay thế' };
const scheduleTones = { APPROVED: 'success', SUBMITTED: 'warning', REJECTED: 'danger' };
const percentFormat = new Intl.NumberFormat('vi-VN', { maximumFractionDigits: 2 });
const dateFormat = new Intl.DateTimeFormat('vi-VN', { dateStyle: 'short', timeStyle: 'short', timeZone: 'Asia/Ho_Chi_Minh' });
const dateOnlyFormat = new Intl.DateTimeFormat('vi-VN', { dateStyle: 'short', timeZone: 'Asia/Ho_Chi_Minh' });
export const amount = value => value == null ? 'Chưa xác định' : percentFormat.format(value) + '%';
export const dateTime = value => value ? dateFormat.format(new Date(value)) : '—';
export const dateOnly = value => value ? dateOnlyFormat.format(new Date(value)) : '—';

export function Badge({ children, tone = 'neutral' }) {
  return <span className={'badge badge--' + tone}><span aria-hidden="true" />{children}</span>;
}

export function ScheduleBadge({ status }) {
  return <Badge tone={scheduleTones[status]}>{scheduleLabels[status] ?? 'Chưa xác định'}</Badge>;
}

export function Meter({ value, label = 'Tiến độ', tone = 'blue' }) {
  return <div className={'meter meter--' + tone}>
    {value != null && <progress aria-label={label} value={Number(value)} max={100} />}
    <span>{amount(value)}</span>
  </div>;
}

export function Loading({ children = 'Đang tải dữ liệu…' }) {
  return <div role="status" className="loading"><span className="spinner" aria-hidden="true" />{children}</div>;
}

export function Feedback({ children, retry, tone = 'error' }) {
  return <div className={'feedback ' + tone} role={tone === 'error' ? 'alert' : 'status'}>
    <Icon name={tone === 'error' ? 'alert' : 'check'} size={18} />
    <span>{children}</span>{retry && <button type="button" onClick={retry}>Thử lại</button>}
  </div>;
}

export function Empty({ children = 'Chưa có dữ liệu.', icon = 'folder' }) {
  return <div className="empty"><span className="section-icon"><Icon name={icon} /></span><p>{children}</p></div>;
}

export function List({ path, children, refresh = 0, empty, pageSize = 10, listRef }) {
  return <Paged key={path} path={path} refresh={refresh} empty={empty} pageSize={pageSize} listRef={listRef}>{children}</Paged>;
}

function Paged({ path, refresh, children, empty, pageSize, listRef }) {
  const [page, setPage] = useState(0);
  const [retry, setRetry] = useState(0);
  const [override, setOverride] = useState(null);
  const pathWithPage = path + (path.includes('?') ? '&' : '?') + 'page=' + page + '&size=' + pageSize;
  const fetchKey = pathWithPage + '|' + refresh + ':' + retry;
  const { error, data, updating } = useDetail(pathWithPage, refresh + ':' + retry);
  const effectiveData = override?.fetchKey === fetchKey ? override.data : data;

  const patchData = updater => {
    setOverride(prev => {
      const base = prev?.fetchKey === fetchKey ? prev.data : data;
      if (!base) return prev;
      const next = updater(base);
      return { fetchKey, data: next };
    });
  };
  const updateItems = updater => patchData(base => {
    const currentItems = base.items ?? base;
    if (!Array.isArray(currentItems)) return base;
    const nextItems = updater(currentItems, base);
    return Array.isArray(base) ? nextItems : { ...base, items: nextItems };
  });
  const prependItem = (item, getKey) => patchData(base => {
    const currentItems = base.items ?? base;
    if (!Array.isArray(currentItems)) return base;
    const nextItems = getKey
      ? [item, ...currentItems.filter(x => getKey(x) !== getKey(item))]
      : [item, ...currentItems];
    if (Array.isArray(base)) return nextItems;
    const nextTotal = Number.isFinite(base.total) ? base.total + 1 : base.total;
    return { ...base, items: nextItems, total: nextTotal };
  });
  const removeItem = predicate => patchData(base => {
    const currentItems = base.items ?? base;
    if (!Array.isArray(currentItems)) return base;
    const nextItems = currentItems.filter(x => !predicate(x));
    const removed = currentItems.length - nextItems.length;
    if (Array.isArray(base)) return nextItems;
    const nextTotal = Number.isFinite(base.total) ? Math.max(0, base.total - removed) : base.total;
    return { ...base, items: nextItems, total: nextTotal };
  });

  useImperativeHandle(listRef, () => ({
    updateItems, prependItem, removeItem, patchData, reload: () => setRetry(r => r + 1),
  }));

  useEffect(() => {
    if (updating || !effectiveData || !Number.isFinite(effectiveData.total)) return;
    const lastPage = Math.max(0, Math.ceil(effectiveData.total / pageSize) - 1);
    if (page > lastPage) setPage(lastPage);
  }, [updating, effectiveData, page, pageSize]);

  if (error) return <Feedback retry={() => setRetry(retry + 1)}>{error.message}</Feedback>;
  if (!effectiveData) return <Loading />;
  const items = effectiveData.items ?? effectiveData;
  if (!Array.isArray(items)) return <Feedback>Dữ liệu trả về không đúng định dạng danh sách.</Feedback>;
  const total = Number.isFinite(effectiveData.total) ? effectiveData.total : null;
  if (total != null && page > 0 && page * pageSize >= total) return <Loading />;
  const hasNext = total == null ? items.length === pageSize : (page + 1) * pageSize < total;
  return <>
    {items.length ? children(items, effectiveData, { updateItems, prependItem, removeItem, patchData }) : <Empty>{empty}</Empty>}
    <Pagination page={page} pageSize={pageSize} total={total} hasNext={hasNext} onPageChange={setPage} />
  </>;
}

export function Pagination({ page, pageSize, total, hasNext, onPageChange }) {
  const totalPages = total == null ? null : Math.max(1, Math.ceil(total / pageSize));
  if (total == null && page === 0 && !hasNext) return null;
  return <footer className="pagination">
    <span>{total == null ? 'Trang ' + (page + 1) : total === 0 ? '0 kết quả' : `${page + 1}/${totalPages}`}</span>
      {(page > 0 || hasNext) && <div>
        <button type="button" disabled={!page} onClick={() => onPageChange(page - 1)}>Trang trước</button>
        <button type="button" disabled={!hasNext} onClick={() => onPageChange(page + 1)}>Trang sau</button>
      </div>}
  </footer>;
}

export function Table({ head, rows, label = 'Bảng dữ liệu', onRowClick, rowClassName }) {
  return <div className="table-scroll" tabIndex={0} role="region" aria-label={label}>
    <table role="table"><thead role="rowgroup"><tr role="row">{head.map((heading, index) =>
      <th key={index} scope="col" role="columnheader">{heading || <span className="sr-only">Thao tác</span>}</th>)}</tr></thead>
      <tbody role="rowgroup">{rows.map(([id, ...cells]) => {
        const classes = [onRowClick && 'clickable-row', rowClassName?.(id)].filter(Boolean).join(' ') || undefined;
        return <tr key={id} role="row" className={classes}
          onClick={onRowClick ? event => { if (!event.target.closest('button,a,input,select,label')) onRowClick(id); } : undefined}>{cells.map((cell, index) => {
          const headingText = typeof head[index] === 'string' ? head[index] : undefined;
          return <td key={index} role="cell" data-field={headingText}>
            {headingText && <span aria-hidden="true" className="mobile-cell-label">{headingText}</span>}
            <div className="cell-value">{cell ?? (headingText ? '—' : null)}</div>
          </td>;
        })}</tr>;
      })}</tbody>
    </table>
  </div>;
}

export function Field({ label, hint, error, ...props }) {
  const id = useId();
  const describedBy = [hint && id + '-hint', error && id + '-error'].filter(Boolean).join(' ') || undefined;
  return <label className="field" htmlFor={id}><span><span id={id + '-label'}>{label}</span>{props.required && <span className="required" aria-hidden="true"> *</span>}</span>
    <input {...props} id={id} aria-invalid={error ? 'true' : undefined} aria-labelledby={id + '-label'} aria-describedby={describedBy} />
    {error && <small id={id + '-error'} className="field-error" role="alert">{error}</small>}
    {hint && <small id={id + '-hint'}>{hint}</small>}
  </label>;
}

export function SearchField({ label, value, onChange }) {
  const id = useId();
  return <label className="search-field" htmlFor={id}>
    <span className="sr-only">{label}</span><Icon name="search" size={18} />
    <input id={id} type="search" placeholder={label} value={value} onChange={event => onChange(event.target.value)} />
  </label>;
}

export function ActionForm({ run, label, children, reset = false, icon, variant = 'primary', className = '', disabled = false }) {
  const [busy, setBusy] = useState(false);
  const [feedback, setFeedback] = useState(null);
  const lock = useRef(false);
  async function submit(event) {
    event.preventDefault();
    if (lock.current || disabled) return;
    const form = event.currentTarget;
    const values = Object.fromEntries(new FormData(form));
    lock.current = true;
    setBusy(true);
    setFeedback(null);
    try {
      const result = await run(values);
      if (result !== false) {
        if (reset) form.reset();
        setFeedback({ ok: true, text: typeof result === 'string' ? result : 'Đã lưu.' });
      }
    } catch (error) {
      setFeedback({ text: error.message, id: error.requestId });
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  return <form onSubmit={submit} className={className} aria-busy={busy}>
    <fieldset disabled={busy}>{children}<button type="submit" className={variant} disabled={disabled}>
      {busy ? <span className="spinner" aria-hidden="true" /> : icon && <Icon name={icon} size={18} />}
      {busy ? 'Đang xử lý…' : label}
    </button></fieldset>
    {feedback && <Feedback tone={feedback.ok ? 'success' : 'error'}>
      {feedback.text}{feedback.id && <small className="request-id">Mã yêu cầu {feedback.id}</small>}
    </Feedback>}
  </form>;
}

export function Dialog({ title, onClose, children, className = '' }) {
  const id = useId();
  const ref = useRef(null);
  useEffect(() => {
    const dialog = ref.current;
    const opener = document.activeElement;
    dialog.showModal();
    return () => {
      if (dialog.open) dialog.close();
      if (opener instanceof HTMLElement && opener.isConnected) opener.focus({ preventScroll: true });
    };
  }, []);
  return <dialog ref={ref} aria-labelledby={id} className={'dialog ' + className} onCancel={event => { event.preventDefault(); onClose(); }}>
    <header><h2 id={id}>{title}</h2><button type="button" className="icon-button" aria-label="Đóng" onClick={onClose}><Icon name="close" /></button></header>
    <div className="dialog-content">{children}</div>
  </dialog>;
}

export function Title({ title, description, compact = false, children }) {
  return <header className={'page-head' + (compact ? ' page-head--compact' : '')}><div><h1>{title}</h1>{description && <p>{description}</p>}</div>
    {children && <div className="page-actions">{children}</div>}
  </header>;
}

export function Box({ title, icon, actions, children, className = '' }) {
  return <section className={'box ' + className}>
    {(title || actions) && <header className="box-head">{title && <h2>{icon && <span className="section-icon"><Icon name={icon} size={18} /></span>}{title}</h2>}{actions}</header>}
    <div className="box-body">{children}</div>
  </section>;
}

export function Segments({ items, active, onChange, label }) {
  return <div className="segments" role="group" aria-label={label}>
    {items.map(([key, text, icon]) => <button type="button" key={key} aria-pressed={active === key} onClick={() => onChange(key)}>
      {icon && <Icon name={icon} size={17} />}{text}
    </button>)}
  </div>;
}

export function useDetail(path, revision = 0) {
  const [state, setState] = useState({});
  useEffect(() => {
    if (!path) return undefined;
    let active = true;
    api(path).then(data => {
      if (active) setState({ path, revision, data });
    }).catch(error => {
      if (active) setState({ path, revision, error });
    });
    return () => { active = false; };
  }, [path, revision]);
  return state.path === path ? { ...state, updating: state.revision !== revision } : {};
}

export function useDebounced(value, milliseconds = 250) {
  const [result, setResult] = useState(value);
  useEffect(() => {
    const timer = setTimeout(() => setResult(value), milliseconds);
    return () => clearTimeout(timer);
  }, [value, milliseconds]);
  return result;
}

function useDirectory(path, id, label, enabled = true) {
  const [names, setNames] = useState({});
  useEffect(() => {
    if (!enabled) return undefined;
    let active = true;
    async function load() {
      const employees = {};
      for (let page = 0; active; page++) {
        const data = await api(path + (path.includes('?') ? '&' : '?') + params({ size: 200, page }).slice(1));
        data.items.forEach(item => { employees[item[id]] = item[label]; });
        if (!data.items.length || (page + 1) * 200 >= data.total) break;
      }
      if (active) setNames(employees);
    }
    load().catch(() => {});
    return () => { active = false; };
  }, [path, id, label, enabled]);
  return names;
}

export const useEmployeeNames = (enabled = true) => useDirectory('/accounts?role=EMPLOYEE', 'id', 'fullName', enabled);
