import { Button, Layout, Menu, Result, Space, Tag, Typography } from 'antd'
import { useEffect, useState, type ReactNode } from 'react'
import { createBrowserRouter, Link, Navigate, Outlet, RouterProvider, useLocation, useNavigate } from 'react-router'
import { ApprovalsPage } from './approval/ApprovalsPage.tsx'
import { CorrectionProvider } from './approval/CorrectionState.tsx'
import { useSession } from './auth/session.ts'
import { mayMakeCustomers, mayOpenAccounts, mayReadAccounts, mayReadCustomers, roleLabel, useStaff, type Staff } from './auth/useStaff.ts'
import { ChangePage } from './customer/ChangePage.tsx'
import { CustomerPage } from './customer/CustomerPage.tsx'
import { RegisterEntityPage } from './customer/entity/RegisterEntityPage.tsx'
import { RegisterPage } from './customer/RegisterPage.tsx'
import { SearchPage } from './customer/SearchPage.tsx'
import { SearchProvider } from './customer/SearchState.tsx'
import { AccountPage } from './deposit/AccountPage.tsx'
import { OpenPage } from './deposit/OpenPage.tsx'

type Screen = { path: string; menu?: string; allowed: (staff: Staff) => boolean; element: ReactNode }

/** The menu and the routes both come from this table, so that they cannot disagree. */
const SCREENS: Screen[] = [
  { path: '/customers', menu: 'Cari nasabah', allowed: mayReadCustomers, element: <SearchPage /> },
  { path: '/customers/new', menu: 'Daftarkan nasabah', allowed: mayMakeCustomers, element: <RegisterPage /> },
  { path: '/customers/entities/new', menu: 'Daftarkan badan usaha', allowed: mayMakeCustomers, element: <RegisterEntityPage /> },
  { path: '/customers/:cifNumber', allowed: mayReadCustomers, element: <CustomerPage /> },
  { path: '/customers/:cifNumber/edit', allowed: mayMakeCustomers, element: <ChangePage /> },
  { path: '/customers/:cifNumber/tabungan/new', allowed: mayOpenAccounts, element: <OpenPage /> },
  { path: '/tabungan/:accountNumber', allowed: mayReadAccounts, element: <AccountPage /> },
  { path: '/approvals', menu: 'Persetujuan', allowed: () => true, element: <ApprovalsPage /> },
]

/**
 * The screens of the logged-in staff member. The router is made here, after login, so that it never sees
 * the code that Keycloak adds to the address.
 */
export function Screens() {
  const [router] = useState(() =>
    createBrowserRouter([
      {
        element: <Frame />,
        errorElement: <Result status="error" title="Terjadi kesalahan di layar ini" subTitle="Muat ulang halaman, lalu coba lagi." />,
        children: [
          ...SCREENS.map((screen) => ({ path: screen.path, element: <Allowed screen={screen} /> })),
          { path: '/', element: <Start /> },
          { path: '/logout', element: <LogOut /> },
          { path: '*', element: <Result status="404" title="Halaman tidak ditemukan" /> },
        ],
      },
    ]),
  )
  return (
    <SearchProvider>
      <CorrectionProvider>
        <RouterProvider router={router} />
      </CorrectionProvider>
    </SearchProvider>
  )
}

function Start() {
  return <Navigate to={mayReadCustomers(useStaff()) ? '/customers' : '/approvals'} replace />
}

/** A screen that is not allowed is never mounted, so it sends nothing. */
function Allowed({ screen }: { screen: Screen }) {
  const staff = useStaff()
  if (screen.allowed(staff)) return screen.element
  return <Result status="403" title="Tidak ada akses" subTitle="Peran Anda tidak memiliki akses ke layar ini." />
}

/** A route, so that an unsent form asks first, as it does for any other way out. */
function LogOut() {
  const { end } = useSession()
  useEffect(() => end('logout'), [end])
  return null
}

function Frame() {
  const staff = useStaff()
  const navigate = useNavigate()
  const { pathname } = useLocation()
  const items = SCREENS.filter((s) => s.menu && s.allowed(staff)).map((s) => ({
    key: s.path,
    label: <Link to={s.path}>{s.menu}</Link>,
  }))

  return (
    <Layout style={{ minHeight: '100vh' }}>
      <Layout.Header style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', paddingInline: 24 }}>
        <Typography.Title level={4} style={{ color: '#fff', margin: 0 }}>
          CBS Syariah · Back Office
        </Typography.Title>
        <Space>
          <Typography.Text style={{ color: '#fff' }}>
            {staff.fullName} · Cabang {staff.branchCode}
          </Typography.Text>
          {staff.roles.map((role) => (
            <Tag key={role}>{roleLabel(role)}</Tag>
          ))}
          <Button onClick={() => void navigate('/logout')}>Keluar</Button>
        </Space>
      </Layout.Header>
      <Layout>
        <Layout.Sider theme="light" width={220}>
          <Menu mode="inline" selectedKeys={[pathname]} items={items} style={{ paddingTop: 8 }} />
        </Layout.Sider>
        <Layout.Content style={{ padding: 24 }}>
          <div style={{ maxWidth: 1100 }}>
            <Outlet />
          </div>
        </Layout.Content>
      </Layout>
    </Layout>
  )
}
