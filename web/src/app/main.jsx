import React, { lazy, Suspense, useCallback, useEffect, useRef, useState, useSyncExternalStore } from 'react';
import { createRoot } from 'react-dom/client';
import { api, current, setSession, subscribe } from '../api/client.js';
import { ActionForm, Dialog, Field, Loading, roles } from '../components/ui.jsx';
import { Icon } from '../components/icons.jsx';
import { ThemeCustomizer, ThemeProvider, WallpaperBackdrop } from '../components/theme.jsx';
import './app.css';
import './director.css';

const Accounts = lazy(() => import('../features/accounts.jsx'));
const Profile = lazy(() => import('../features/accounts.jsx').then(module => ({ default: module.Profile })));
const Projects = lazy(() => import('../features/projects.jsx'));
const Notices = lazy(() => import('../features/reporting.jsx').then(module => ({ default: module.Notices })));
const Recovery = lazy(() => import('../features/recovery.jsx'));
const navigation = {
  DIRECTOR: [['projects', 'Theo dõi nhân viên', 'users'], ['statistics', 'Thống kê', 'chart'], ['schedules', 'Lịch chờ duyệt', 'calendar'], ['notices', 'Thông báo và báo cáo', 'bell'], ['accounts', 'Tài khoản', 'shield']],
  EMPLOYEE: [['projects', 'Dự án của tôi', 'folder'], ['recovery', 'Thu hồi đất', 'alert'], ['notices', 'Thông báo', 'bell'], ['profile', 'Hồ sơ cá nhân', 'users']],
  ADMIN: [['accounts', 'Quản lý tài khoản', 'shield']],
};
const pages = { accounts: Accounts, profile: Profile, projects: Projects, recovery: Recovery, notices: Notices };
const directorPages = {
  accounts: lazy(() => import('../features/directorAccounts.jsx')),
  projects: lazy(() => import('../features/directorProjects.jsx')),
  statistics: lazy(() => import('../features/directorReporting.jsx').then(module => ({ default: module.Statistics }))),
  schedules: lazy(() => import('../features/directorSchedules.jsx')),
  notices: lazy(() => import('../features/directorReporting.jsx').then(module => ({ default: module.Notices }))),
};
const currentTime = new Intl.DateTimeFormat('vi-VN', {
  dateStyle: 'long', timeStyle: 'short', timeZone: 'Asia/Ho_Chi_Minh',
});

function Logo({ dark = false }) {
  return <div className={'logo' + (dark ? ' logo--dark' : '')}>
    <span className="logo-mark"><Icon name="layers" size={23} /></span>
    <span><strong>Phát triển quỹ đất</strong><small>Trung tâm PTQĐ</small></span>
  </div>;
}

function Login({ reason }) {
  const [visible, setVisible] = useState(false);
  return <main className="login">
    <div className="login-tools"><ThemeCustomizer /></div>
    <div className="login-visual">
      <Logo dark />
      <div className="login-copy">
        <span className="login-kicker"><span /> Hệ thống quản lý nội bộ</span>
        <h1>Quản lý tiến độ<br />thu hồi đất</h1>
        <p>Theo dõi nhân sự, hồ sơ và tiến độ 12 bước trong từng dự án.</p>
      </div>
      <div className="login-map" aria-hidden="true" />
    </div>
    <div className="login-area">
      <div className="login-card">
        <span className="section-icon"><Icon name="shield" size={24} /></span>
        <h2>Đăng nhập</h2>
        <p className="muted">Sử dụng tài khoản do Trung tâm cấp.</p>
        {reason && <p role="alert" className="feedback error">{reason}</p>}
        <ActionForm className="login-form" label="Đăng nhập" icon="arrow" run={async body => setSession(await api('/auth/login', { method: 'POST', body }))}>
          <Field label="Tên đăng nhập" name="username" autoComplete="username" required />
          <div className="password-wrap">
            <Field label="Mật khẩu" name="password" type={visible ? 'text' : 'password'} autoComplete="current-password" required />
            <button type="button" className="icon-button password-toggle" aria-label={visible ? 'Ẩn mật khẩu' : 'Hiện mật khẩu'}
              onClick={() => setVisible(!visible)}><Icon name={visible ? 'eyeOff' : 'eye'} /></button>
          </div>
        </ActionForm>
      </div>
    </div>
  </main>;
}

function NavLinks({ items, page, unreadCount = 0, onNavigate }) {
  return <nav aria-label="Điều hướng chính">
    {items.map(([key, label, icon]) => {
      const badge = key === 'notices' && unreadCount > 0 ? unreadCount : 0;
      return <a key={key} href={'#' + key} aria-current={page === key ? 'page' : undefined}
        onClick={() => onNavigate(key)}>
        <Icon name={icon} /><span>{label}</span>
        {badge > 0 && <span className="nav-badge" aria-label={badge + ' thông báo chưa đọc'}>{badge > 99 ? '99+' : badge}</span>}
        <Icon name="chevron" size={15} />
      </a>;
    })}
  </nav>;
}

function Workspace({ user, rememberLogout }) {
  const [now, setNow] = useState(() => new Date());
  const [unreadCount, setUnreadCount] = useState(0);
  const hasNotices = user.role === 'EMPLOYEE' || user.role === 'DIRECTOR';
  const refreshUnread = useCallback(() => {
    if (!hasNotices) return;
    api('/notifications?unread=true&size=1')
      .then(res => setUnreadCount(res?.total ?? 0))
      .catch(() => {});
  }, [hasNotices]);
  useEffect(() => {
    const updateTime = () => {
      setNow(new Date());
      refreshUnread();
    };
    refreshUnread();
    const timer = window.setInterval(updateTime, 30_000);
    document.addEventListener('visibilitychange', updateTime);
    window.addEventListener('focus', updateTime);
    window.addEventListener('ptqd:notifications-changed', refreshUnread);
    return () => {
      window.clearInterval(timer);
      document.removeEventListener('visibilitychange', updateTime);
      window.removeEventListener('focus', updateTime);
      window.removeEventListener('ptqd:notifications-changed', refreshUnread);
    };
  }, [refreshUnread]);
  const items = navigation[user.role];
  const hashBase = () => location.hash.split(/[/?]/, 1)[0];
  const validPage = () => items.find(([id]) => hashBase() === '#' + id)?.[0] ?? items[0][0];
  const [page, setPage] = useState(validPage);
  const [routeTarget, setRouteTarget] = useState(null);
  const [mobileOpen, setMobileOpen] = useState(false);
  const [loggingOut, setLoggingOut] = useState(false);
  const main = useRef(null);
  const role = roles[user.role];
  const label = items.find(([key]) => key === page)[1];
  const Page = (user.role === 'DIRECTOR' ? directorPages : pages)[page];

  useEffect(() => {
    refreshUnread();
  }, [page, refreshUnread]);

  useEffect(() => {
    const handle = () => setPage(validPage());
    window.addEventListener('hashchange', handle);
    return () => window.removeEventListener('hashchange', handle);
  }, [items]);

  function navigate(key, target = null) {
    setRouteTarget(target);
    setPage(key);
    setMobileOpen(false);
    requestAnimationFrame(() => main.current?.focus());
  }

  async function logout() {
    setLoggingOut(true);
    try { await api('/auth/logout', { method: 'POST' }); }
    catch (error) {
      if (error.status !== 401) rememberLogout('Phiên đã đóng trên thiết bị này. Máy chủ chưa xác nhận đăng xuất.');
    } finally { setSession(null); }
  }

  const profile = <><span className="avatar">{user.role === 'DIRECTOR' ? 'GĐ' : user.role === 'ADMIN' ? 'QT' : 'NV'}</span><span>{role}</span></>;
  const signOut = <button type="button" className="sign-out" onClick={logout} disabled={loggingOut}><Icon name="logout" size={18} />{loggingOut ? 'Đang đăng xuất…' : 'Đăng xuất'}</button>;

  return <div className="workspace">
    <a href="#main-content" className="skip-link" onClick={event => { event.preventDefault(); main.current?.focus(); }}>Đến nội dung chính</a>
    <aside className="sidebar">
      <a className="brand-home" href={'#' + items[0][0]} onClick={() => navigate(items[0][0])}><Logo dark /></a>
      <p className="nav-label">Không gian làm việc</p>
      <NavLinks items={items} page={page} unreadCount={unreadCount} onNavigate={navigate} />
      <div className="sidebar-footer"><div className="profile">{profile}</div>{signOut}</div>
    </aside>
    <div className="workspace-main">
      <header className="topbar">
        <button type="button" className="icon-button mobile-menu" aria-label="Mở điều hướng" onClick={() => setMobileOpen(true)}><Icon name="menu" /></button>
        <div className="breadcrumb"><span>Không gian làm việc</span><Icon name="chevron" size={15} /><strong>{label}</strong></div>
        <div className="topbar-date"><Icon name="calendar" size={17} /><time dateTime={now.toISOString()}>{currentTime.format(now)}</time></div>
        <ThemeCustomizer />
        <div className="profile topbar-profile">{profile}</div>
      </header>
      <main ref={main} id="main-content" className="content" tabIndex={-1}>
        <Suspense fallback={<Loading />}><Page key={page} user={user} target={routeTarget} clearTarget={() => setRouteTarget(null)} navigate={(key, target = null) => { location.hash = key; navigate(key, target); }} /></Suspense>
      </main>
    </div>
    {mobileOpen && <Dialog title="Điều hướng" className="mobile-drawer" onClose={() => setMobileOpen(false)}>
      <NavLinks items={items} page={page} unreadCount={unreadCount} onNavigate={navigate} />{signOut}
    </Dialog>}
  </div>;
}

function App() {
  const user = useSyncExternalStore(subscribe, current, current);
  const [logoutNote, setLogoutNote] = useState('');
  return <ThemeProvider>
    <WallpaperBackdrop />
    {user && navigation[user.role]
      ? <Workspace key={user.accountId} user={user} rememberLogout={setLogoutNote} />
      : <Login reason={logoutNote} />}
  </ThemeProvider>;
}

createRoot(document.getElementById('root')).render(<App />);

