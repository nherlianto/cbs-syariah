import { Button, Card, Result, Spin, Typography } from 'antd'
import type { ReactNode } from 'react'
import { useAuth } from 'react-oidc-context'

/** Renders children only for a logged-in staff member; otherwise shows the login screen. */
export function RequireLogin({ children }: { children: ReactNode }) {
  const auth = useAuth()

  if (auth.isLoading || auth.activeNavigator) {
    return <Spin fullscreen tip="Signing in…" />
  }

  if (auth.error) {
    return (
      <Result
        status="error"
        title="Sign-in failed"
        subTitle={auth.error.message}
        extra={<Button type="primary" onClick={() => void auth.signinRedirect()}>Try again</Button>}
      />
    )
  }

  if (!auth.isAuthenticated) {
    return (
      <div style={{ minHeight: '100vh', display: 'grid', placeItems: 'center' }}>
        <Card style={{ width: 360, textAlign: 'center' }}>
          <Typography.Title level={3}>CBS Syariah</Typography.Title>
          <Typography.Paragraph type="secondary">Back office for bank staff</Typography.Paragraph>
          <Button type="primary" size="large" block onClick={() => void auth.signinRedirect()}>
            Log in
          </Button>
        </Card>
      </div>
    )
  }

  return children
}
