import { ConfigProvider } from 'antd'
import idID from 'antd/locale/id_ID'
import { IdleLogout } from './auth/IdleLogout.tsx'
import { RequireLogin } from './auth/RequireLogin.tsx'
import { StaffProvider } from './auth/StaffProvider.tsx'
import { Screens } from './Screens.tsx'
import { theme } from './theme.ts'

export default function App() {
  return (
    <ConfigProvider locale={idID} theme={theme}>
      <RequireLogin>
        <IdleLogout />
        <StaffProvider>
          <Screens />
        </StaffProvider>
      </RequireLogin>
    </ConfigProvider>
  )
}
