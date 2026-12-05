import React, { useReducer, useRef, useState } from 'react';
import { api, params } from '../api/client.js';
import { ActionForm, Badge, Box, Dialog, Empty, Feedback, Field, List, Loading, SearchField, Table, dateTime, useDebounced, useDetail, useEmployeeNames } from '../components/ui.jsx';
import { Icon } from '../components/icons.jsx';

const historyOutcomes = { GRAY: 'Chưa xong', GREEN: 'Đồng ý', RED: 'Từ chối' };
const historyTones = { GREEN: 'success', RED: 'danger', GRAY: 'neutral' };
const stepCode = n => 'Bước ' + String(n).padStart(2, '0');

export function CitizenRecordDialog({ projectId, citizen, stepNo, employeeId, onClose }) {
  const parcelQuery = params({ employeeId, stepNo });
  const parcels = useDetail(`/projects/${projectId}/citizens/${citizen.projectCitizenId}/parcels${parcelQuery}`);
  const history = useDetail(`/projects/${projectId}/citizens/${citizen.projectCitizenId}/history`);
  const parcelItems = parcels.data?.items ?? [];
  const historyItems = history.data?.items ?? [];

  return <Dialog title={'Hồ sơ hộ dân · ' + citizen.fullName} className="wide-dialog" onClose={onClose}>
    <div className="detail-block">
      <div className="inline">
        <strong>{citizen.fullName}</strong>
        {citizen.identityKey && <Badge tone="info">{citizen.identityKey}</Badge>}
        {citizen.rejectedStep != null && <Badge tone="danger">{'Đã từ chối tại ' + stepCode(citizen.rejectedStep)}</Badge>}
      </div>
      {citizen.address && <div><small>Địa chỉ: {citizen.address}</small></div>}
      {citizen.note && <div><small>Ghi chú / Lý do gần nhất: {citizen.note}</small></div>}
    </div>

    <div className="page-stack">
      <div>
        <h3>Thông tin thửa đất</h3>
        {parcels.error ? <Feedback>{parcels.error.message}</Feedback>
          : !parcels.data ? <Loading>Đang tải danh sách thửa đất…</Loading>
          : parcelItems.length ? <Table label="Các thửa đất của hộ dân"
              head={['Địa bàn', 'Tờ bản đồ', 'Số thửa', 'Diện tích (m²)', 'Mục đích / Loại đất', 'Hoa màu / Tài sản', 'Đặc điểm / Văn bản']}
              rows={parcelItems.map(parcel => [
                parcel.id,
                parcel.locality || '—',
                parcel.mapSheet || '—',
                parcel.parcelNo || '—',
                parcel.areaM2 ?? '—',
                parcel.landUse || '—',
                parcel.crops || '—',
                parcel.characteristics || '—',
              ])} />
          : <Empty icon="map">Hồ sơ này chưa có thông tin thửa đất chi tiết.</Empty>}
      </div>

      <div className="form-divider">
        <h3>Lịch sử xử lý qua các bước</h3>
        {history.error ? <Feedback>{history.error.message}</Feedback>
          : !history.data ? <Loading>Đang tải lịch sử hồ sơ…</Loading>
          : historyItems.length ? <Table label="Lịch sử cập nhật kết quả các bước"
              head={['Bước', 'Trạng thái mới', 'Trước đó', 'Ghi chú / Lý do', 'Phiên bản', 'Thời điểm']}
              rows={historyItems.map((entry, idx) => [
                `${entry.stepNo}-${entry.resultVersion}-${idx}`,
                <strong>{stepCode(entry.stepNo)}</strong>,
                <Badge tone={historyTones[entry.status] ?? 'neutral'}>{historyOutcomes[entry.status] ?? entry.status}</Badge>,
                entry.oldStatus ? (historyOutcomes[entry.oldStatus] ?? entry.oldStatus) : 'Mới ghi',
                entry.note || '—',
                'v' + entry.resultVersion,
                dateTime(entry.changedAt),
              ])} />
          : <Empty icon="file">Chưa có lịch sử cập nhật kết quả bước nào cho hồ sơ này.</Empty>}
      </div>
    </div>
  </Dialog>;
}

export default function ProjectCitizens({ projectId, director, refresh = 0, onChanged }) {
  const [search, setSearch] = useState('');
  const [editor, setEditor] = useState(null);
  const [viewing, setViewing] = useState(null);
  const [removing, setRemoving] = useState(null);
  const [saving, setSaving] = useState(false);
  const [revision, reload] = useReducer(value => value + 1, 0);
  const listRef = useRef(null);
  const requestKey = useRef(null);
  const term = useDebounced(search);
  const names = useEmployeeNames(director);
  const path = '/projects/' + projectId + '/citizens';

  async function save(values) {
    setSaving(true);
    try {
      const editingId = editor.projectCitizenId;
      await api(path + (editingId ? '/' + editingId : ''), {
        method: editingId ? 'PUT' : 'POST',
        headers: editingId ? undefined : { 'Idempotency-Key': requestKey.current },
        body: { ...values, version: editor.version ?? 0 },
      });
      listRef.current?.reload();
      setEditor(null);
      onChanged?.();
    } catch (error) {
      if (error.status === 409) {
        reload();
        throw new Error('Hồ sơ đã thay đổi hoặc mã người dân đã tồn tại. Đóng cửa sổ và kiểm tra lại danh sách.');
      }
      throw error;
    } finally {
      setSaving(false);
    }
  }

  return <Box title={director ? 'Tất cả người dân trong dự án' : 'Hồ sơ người dân tôi phụ trách'} icon="users" actions={!director &&
    <button type="button" className="primary" onClick={() => {
      requestKey.current = crypto.randomUUID();
      setEditor({});
    }}><Icon name="plus" size={18} />Thêm người dân</button>}>
    <SearchField label="Tìm theo họ tên hoặc mã người dân" value={search} onChange={setSearch} />
    <List listRef={listRef} path={path + params({ search: term })} refresh={refresh + ':' + revision} empty="Dự án chưa có người dân phù hợp.">
      {items => <Table label="Danh sách người dân trong dự án"
        head={director
          ? ['Họ và tên', 'Mã người dân', 'Địa chỉ', 'Nhân viên phụ trách', 'Bước hoàn thành', '']
          : ['Họ và tên', 'Mã người dân', 'Địa chỉ', 'Số thửa', 'Bước hoàn thành', '']}
        rows={items.map(person => {
          const progressCell = person.rejectedStep != null
            ? <div className="inline"><span>{person.completed + '/12'}</span><Badge tone="danger">{'Cưỡng chế · Bước ' + String(person.rejectedStep).padStart(2, '0')}</Badge></div>
            : person.completed + '/12';
          return director
            ? [person.projectCitizenId, person.fullName, person.identityKey, person.address, names[person.employeeId] || 'Thành viên dự án', progressCell, null]
            : [
                person.projectCitizenId,
                person.fullName,
                person.identityKey,
                person.address,
                person.parcelCount ?? 0,
                progressCell,
                <div className="row-actions employee-row-actions">
                  <button type="button" className="text-button" onClick={() => setViewing(person)}>
                    <Icon name="eye" size={16} />Thửa đất &amp; Lịch sử
                  </button>
                  {person.editable && <button type="button" className="text-button" onClick={() => setEditor(person)}>Sửa</button>}
                </div>,
              ];
        })} />}
    </List>
    {viewing && <CitizenRecordDialog projectId={projectId} citizen={viewing} onClose={() => setViewing(null)} />}
    {editor && <Dialog title={editor.projectCitizenId ? 'Sửa hồ sơ người dân' : 'Thêm người dân'} onClose={() => setEditor(null)}>
      <ActionForm label="Lưu người dân" icon="check" run={save}>
        <Field label="Họ và tên" name="fullName" defaultValue={editor.fullName ?? ''} required maxLength={200} />
        <Field label="Mã người dân nội bộ" name="identityKey" defaultValue={editor.identityKey ?? ''} maxLength={200} />
        <Field label="Địa chỉ" name="address" defaultValue={editor.address ?? ''} maxLength={2000} />
      </ActionForm>
      {editor.projectCitizenId && <div className="form-divider">
        <button type="button" className="danger-button" disabled={saving} onClick={() => {
          setRemoving(editor);
          setEditor(null);
        }}>Xóa khỏi dự án</button>
      </div>}
    </Dialog>}
    {removing && <Dialog title="Xóa người dân khỏi dự án" onClose={() => setRemoving(null)}>
      <p>Bạn muốn xóa {removing.fullName} khỏi danh sách đang theo dõi? Tiến độ hiện tại sẽ được tính lại. Lịch sử đã ghi được lưu để đối chiếu.</p>
      <ActionForm label="Xác nhận xóa khỏi dự án" variant="danger-button" run={async () => {
        try {
          const targetId = removing.projectCitizenId;
          await api(path + '/' + targetId + params({ version: removing.version }), { method: 'DELETE' });
          setRemoving(null);
          listRef.current?.reload();
          onChanged?.();
        } catch (error) {
          if (error.status === 409 || error.status === 404) {
            reload();
            throw new Error('Hồ sơ đã thay đổi. Đóng cửa sổ và kiểm tra lại danh sách.');
          }
          throw error;
        }
      }} />
    </Dialog>}
    {!director && <p className="muted">Bạn có thể xem thửa đất, lịch sử bước, sửa và xóa các hồ sơ mình đang phụ trách. Hồ sơ thêm mới được đưa vào phạm vi tiến độ 12 bước của bạn.</p>}
  </Box>;
}
