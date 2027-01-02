import { Alert, Button, Card, Result, Spin, Typography } from 'antd'
import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react'
import { useAuth } from 'react-oidc-context'
import { SessionContext, type EndReason } from './session.ts'

/** In the address after Keycloak sends back someone who was logged out for inactivity. */
const IDLE_RETURN = '?keluar=tidak-aktif'

const END_MESSAGES: Record<EndReason, string | null> = {
  idle: 'Anda dikeluarkan karena tidak ada aktivitas selama 15 menit.',
  expired: 'Sesi Anda telah berakhir. Silakan masuk lagi.',
  logout: null,
}

/** Renders children only for a logged-in staff member; otherwise shows the login screen. */
export function RequireLogin({ children }: { children: ReactNode }) {
  const auth = useAuth()
  const [ended, setEnded] = useState<EndReason | null>(null)
  const end = useCallback((reason: EndReason) => setEnded((current) => current ?? reason), [])
  const session = useMemo(() => ({ end }), [end])
  const { removeUser, signoutRedirect } = auth

  // Runs after the children are gone, so that no unsent form can ask to stay.
  useEffect(() => {
    if (!ended) return
    if (ended === 'expired') {
      void removeUser()
      return
    }
    const home = `${window.location.origin}/`
    signoutRedirect({ post_logout_redirect_uri: ended === 'idle' ? home + IDLE_RETURN : home }).catch(() => removeUser())
    // Once per ending: the functions are the same ones throughout.
    // eslint-disable-next-line react/exhaustive-deps
  }, [ended])

  if (ended) return <LoginCard message={END_MESSAGES[ended]} />

  if (auth.activeNavigator || (auth.isLoading && !auth.isAuthenticated)) {
    return <Spin fullscreen description="Memproses…" />
  }

  // A renewal that fails in the background also sets auth.error. Whoever is logged in keeps their
  // screen: the backend's 401 decides when the session is over.
  if (!auth.isAuthenticated && auth.error) {
    return (
      <Result
        status="error"
        title="Gagal masuk"
        subTitle="Layanan login tidak dapat dihubungi atau menolak permintaan ini."
        extra={
          <Button type="primary" onClick={() => void auth.signinRedirect()}>
            Coba lagi
          </Button>
        }
      />
    )
  }

  if (!auth.isAuthenticated) {
    return <LoginCard message={window.location.search === IDLE_RETURN ? END_MESSAGES.idle : null} />
  }

  return <SessionContext value={session}>{children}</SessionContext>
}

function LoginCard({ message }: { message: string | null }) {
  const auth = useAuth()
  return (
    <div style={{ minHeight: '100vh', display: 'grid', placeItems: 'center' }}>
      <Card style={{ width: 360, textAlign: 'center' }}>
        <Typography.Title level={3}>CBS Syariah</Typography.Title>
        <Typography.Paragraph type="secondary">Back office untuk staf bank</Typography.Paragraph>
        {message && <Alert type="info" title={message} style={{ marginBottom: 16, textAlign: 'left' }} />}
        <Button type="primary" size="large" block onClick={() => void auth.signinRedirect()}>
          Masuk
        </Button>
      </Card>
    </div>
  )
}
