import React, { useReducer, useState } from 'react';
import { api, params } from '../api/client.js';
import { ActionForm, Badge, Box, Dialog, Feedback, Field, List, SearchField, Table, Title, roles, useDebounced } from '../components/ui.jsx';
import { Icon } from '../components/icons.jsx';

export default function Accounts({ user }) {
  const [revision, reload] = useReducer(value => value + 1, 0);
  const [search, setSearch] = useState('');
  const [role, setRole] = useState('');
  const [panel, setPanel] = useState(null);
  const [notice, setNotice] = useState(null);
  const [openingProfile, setOpeningProfile] = useState(false);
  const term = useDebounced(search);
  const admin = user.role === 'ADMIN';

  function completed(message) {
    setPanel(null);
    setNotice({ message });
    reload();
  }

  async function openProfile() {
    setOpeningProfile(true);
    setNotice(null);
    try { setPanel({ account: await api('/accounts/me') }); }
    catch (error) { setNotice({ message: error.message, error: true }); }
    finally { setOpeningProfile(false); }
  }

  return <>
    <Title title="Tài khoản" description="Cấp quyền truy cập và quản lý trạng thái tài khoản nội bộ.">
      {!admin && <button type="button" onClick={openProfile} disabled={openingProfile}>
        <Icon name="users" size={18} />{openingProfile ? 'Đang mở…' : 'Hồ sơ cá nhân'}
      </button>}
      <button type="button" className="primary" onClick={() => setPanel({ create: true })}><Icon name="plus" size={18} />Cấp tài khoản</button>
    </Title>
    <div className="page-stack">
      {notice && <Feedback tone={notice.error ? 'error' : 'success'}>{notice.message}</Feedback>}
      <Box title="Danh sách tài khoản" icon="shield" actions={<SearchField label="Tìm tài khoản" value={search} onChange={setSearch} />}>
        {admin && <div className="filter-bar"><label className="field">Vai trò
          <select value={role} onChange={event => setRole(event.target.value)}>
            <option value="">Tất cả vai trò</option><option value="EMPLOYEE">Nhân viên</option><option value="DIRECTOR">Giám đốc</option>
          </select>
        </label></div>}
        <List path={'/accounts' + params({ search: term, role })} refresh={revision} empty="Không có tài khoản phù hợp.">
          {items => <Table label="Danh sách tài khoản" head={['Tài khoản', 'Vai trò', 'Trạng thái', '']} rows={items.map(account => [
            account.id, <div className="row-title"><strong>{account.fullName}</strong><small>{account.username}</small></div>,
            roles[account.role] ?? account.role,
            <Badge tone={account.active ? 'success' : 'neutral'}>{account.active ? 'Hoạt động' : 'Vô hiệu hóa'}</Badge>,
            <button type="button" className="text-button" onClick={() => setPanel({ account })}>Quản lý <Icon name="chevron" size={16} /></button>,
          ])} />}
        </List>
      </Box>
    </div>
    {panel?.create && <Dialog title="Cấp tài khoản" onClose={() => setPanel(null)}>
      <ActionForm label="Tạo tài khoản" icon="plus" run={async body => {
        await api('/accounts', { method: 'POST', body });
        completed('Đã lưu. Tài khoản đã được tạo.');
      }}>
        <Field label="Tên đăng nhập" name="username" required />
        <Field label="Họ tên" name="fullName" required />
        <label className="field">Vai trò<select name="role" defaultValue="EMPLOYEE">
          <option value="EMPLOYEE">Nhân viên</option>{admin && <option value="DIRECTOR">Giám đốc</option>}
        </select></label>
        <Field label="Mật khẩu ban đầu" name="initialPassword" type="password" autoComplete="new-password" minLength={12} required
          hint="Nhập ít nhất 12 ký tự." />
      </ActionForm>
    </Dialog>}
    {panel?.account && <AccountDialog account={panel.account} user={user} close={() => setPanel(null)} completed={completed} />}
  </>;
}

function AccountDialog({ account, user, close, completed }) {
  const path = '/accounts/' + account.id;
  const [deactivating, setDeactivating] = useState(false);
  return <Dialog title={account.fullName} onClose={close}>
    <div className="inline"><Badge tone="info">{roles[account.role]}</Badge>
      <Badge tone={account.active ? 'success' : 'neutral'}>{account.active ? 'Hoạt động' : 'Vô hiệu hóa'}</Badge></div>
    <ActionForm label="Lưu hồ sơ" icon="check" run={async body => {
      await api(path, { method: 'PATCH', body: { ...body, version: account.version } });
      completed('Đã cập nhật hồ sơ.');
    }}>
      <Field label="Họ tên" name="fullName" defaultValue={account.fullName} required />
      <div className="grid">
        <Field label="Email" type="email" name="email" autoComplete="email" defaultValue={account.email ?? ''} />
        <Field label="Điện thoại" type="tel" name="phone" autoComplete="tel" defaultValue={account.phone ?? ''} />
      </div>
    </ActionForm>
    <div className="form-divider">
      <ActionForm label="Đặt lại mật khẩu" variant="secondary" run={async body => {
        await api(path + '/reset-password', { method: 'POST', body: { ...body, version: account.version } });
        completed('Đã đặt lại mật khẩu.');
      }}>
        <Field label="Mật khẩu mới" name="newPassword" type="password" autoComplete="new-password" required
          hint="Đặt lại mật khẩu sẽ thu hồi các phiên đang hoạt động." />
      </ActionForm>
    </div>
    {account.active && account.id !== user.accountId && <div className="form-divider">
      {deactivating ? <div className="page-stack">
        <p>Tài khoản sẽ mất quyền đăng nhập. Nhân viên cần chuyển giao phần việc còn dở trước khi vô hiệu hóa.</p>
        <div className="review-actions">
          <ActionForm label="Xác nhận vô hiệu hóa" variant="danger-button" run={async () => {
            await api(path + '/status', { method: 'PATCH', body: { active: false, version: account.version } });
            completed('Đã vô hiệu hóa tài khoản.');
          }} />
          <button type="button" onClick={() => setDeactivating(false)}>Hủy</button>
        </div>
      </div> : <button type="button" className="danger-button" onClick={() => setDeactivating(true)}>Vô hiệu hóa tài khoản</button>}
    </div>}
  </Dialog>;
}
