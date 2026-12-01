import React, { useReducer, useRef, useState } from 'react';
import { api, params } from '../api/client.js';
import { ActionForm, Badge, Box, Dialog, Feedback, Field, List, SearchField, Table, useDebounced, useEmployeeNames } from '../components/ui.jsx';

export default function ProjectCitizens({ projectId, director, onChanged }) {
  const [search, setSearch] = useState('');
  const [editor, setEditor] = useState(null);
  const [removing, setRemoving] = useState(null);
  const [saving, setSaving] = useState(false);
  const [revision, reload] = useReducer(value => value + 1, 0);
  const requestKey = useRef(null);
  const term = useDebounced(search);
  const names = useEmployeeNames(director);
  const path = '/projects/' + projectId + '/citizens';
  function changed() { reload(); onChanged(); }
  async function save(values) {
    setSaving(true);
    try {
      await api(path + (editor.projectCitizenId ? '/' + editor.projectCitizenId : ''), {
        method: editor.projectCitizenId ? 'PUT' : 'POST',
        headers: editor.projectCitizenId ? undefined : { 'Idempotency-Key': requestKey.current },
        body: { ...values, version: editor.version ?? 0 },
      });
      setEditor(null);
      changed();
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
    }}>Thêm người dân</button>}>
    <SearchField label="Tìm theo họ tên hoặc mã người dân" value={search} onChange={setSearch} />
    <List path={path + params({ search: term })} refresh={revision} empty="Dự án chưa có người dân phù hợp.">
      {items => <Table label="Danh sách người dân trong dự án"
        head={director
          ? ['Họ và tên', 'Mã người dân', 'Địa chỉ', 'Nhân viên phụ trách', 'Bước hoàn thành', '']
          : ['Họ và tên', 'Mã người dân', 'Địa chỉ', 'Bước hoàn thành', '']}
        rows={items.map(person => {
          const progressCell = person.rejectedStep != null
            ? <div className="inline"><span>{person.completed + '/12'}</span><Badge tone="danger">{'Cưỡng chế · Bước ' + String(person.rejectedStep).padStart(2, '0')}</Badge></div>
            : person.completed + '/12';
          return director
            ? [person.projectCitizenId, person.fullName, person.identityKey, person.address, names[person.employeeId] || 'Thành viên dự án', progressCell, null]
            : [person.projectCitizenId, person.fullName, person.identityKey, person.address, progressCell,
              person.editable ? <button type="button" className="text-button" onClick={() => setEditor(person)}>Chi tiết</button> : null];
        })} />}
    </List>
    {editor && <Dialog title={editor.projectCitizenId ? 'Chi tiết người dân' : 'Thêm người dân'} onClose={() => setEditor(null)}>
      <ActionForm label="Lưu người dân" run={save}>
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
          await api(path + '/' + removing.projectCitizenId + params({ version: removing.version }), { method: 'DELETE' });
          setRemoving(null);
          changed();
        } catch (error) {
          if (error.status === 409 || error.status === 404) {
            reload();
            throw new Error('Hồ sơ đã thay đổi. Đóng cửa sổ và kiểm tra lại danh sách.');
          }
          throw error;
        }
      }} />
    </Dialog>}
    {!director && <p className="muted">Bạn có thể sửa và xóa các hồ sơ mình đang phụ trách. Hồ sơ thêm mới được đưa vào phạm vi tiến độ 12 bước của bạn.</p>}
  </Box>;
}
