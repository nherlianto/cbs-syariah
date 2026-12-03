import { Alert, Button, Layout, Space, Spin, Tag, Typography } from 'antd'
import { useAuth } from 'react-oidc-context'
import { useStaff } from './auth/useStaff.ts'

const { Header, Content } = Layout

export default function App() {
  const auth = useAuth()
  const staff = useStaff()

  return (
    <Layout style={{ minHeight: '100vh' }}>
      <Header style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
        <Typography.Title level={4} style={{ color: '#fff', margin: 0 }}>
          CBS Syariah · Back Office
        </Typography.Title>
        <Space>
          {staff.status === 'loaded' && (
            <>
              <Typography.Text style={{ color: '#fff' }}>
                {staff.staff.fullName} · Branch {staff.staff.branchCode}
              </Typography.Text>
              {staff.staff.roles.map((role) => (
                <Tag key={role}>{role.toLowerCase()}</Tag>
              ))}
            </>
          )}
          <Button onClick={() => void auth.signoutRedirect()}>Log out</Button>
        </Space>
      </Header>
      <Content style={{ padding: 24 }}>
        {staff.status === 'loading' && <Spin />}
        {staff.status === 'error' && <Alert type="error" showIcon message={staff.message} />}
        {staff.status === 'loaded' && (
          <Typography.Paragraph>Modules will appear here as they are built.</Typography.Paragraph>
        )}
      </Content>
    </Layout>
  )
}
