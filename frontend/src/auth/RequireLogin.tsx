import { Alert, Button, Card, Result, Spin, Typography } from 'antd'
import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react'
import { useAuth } from 'react-oidc-context'
import { keycloakAnswers } from './keycloak.ts'
import { SESSION_CHANNEL, SessionContext, type EndReason } from './session.ts'

/** In the address after Keycloak sends back someone who was logged out for inactivity. */
const IDLE_RETURN = '?keluar=tidak-aktif'

const END_MESSAGES: Record<EndReason, string | null> = {
  idle: 'Anda dikeluarkan karena tidak ada aktivitas selama 15 menit.',
  expired: 'Sesi Anda telah berakhir. Silakan masuk lagi.',
  logout: null,
}
const STILL_LOGGED_IN =
  'Layanan login tidak dapat dihubungi, sehingga Anda mungkin belum keluar dari sana. Tutup browser ini agar orang lain tidak dapat masuk dengan akun Anda.'

/** Renders children only for a logged-in staff member; otherwise shows the login screen. */
export function RequireLogin({ children }: { children: ReactNode }) {
  const auth = useAuth()
  const [ended, setEnded] = useState<{ reason: EndReason; inOtherTab: boolean } | null>(null)
  const [logoutFailed, setLogoutFailed] = useState(false)
  const [loggingOut, setLoggingOut] = useState(false)
  const end = useCallback((reason: EndReason) => setEnded((current) => current ?? { reason, inOtherTab: false }), [])
  const session = useMemo(() => ({ end }), [end])
  const { removeUser, signoutRedirect, isAuthenticated } = auth

  useEffect(() => {
    if (!isAuthenticated) return
    const channel = new BroadcastChannel(SESSION_CHANNEL)
    channel.onmessage = ({ data }: MessageEvent<EndReason>) =>
      setEnded((current) => current ?? { reason: data, inOtherTab: true })
    return () => channel.close()
  }, [isAuthenticated])

  // Runs after the children are gone, so that no unsent form can ask to stay.
  useEffect(() => {
    if (!ended) return
    // The tab where the session ended is the one that logs out of Keycloak.
    if (ended.reason === 'expired' || ended.inOtherTab) {
      void removeUser()
      return
    }
    const channel = new BroadcastChannel(SESSION_CHANNEL)
    channel.postMessage(ended.reason)
    channel.close()
    const home = `${window.location.origin}/`
    const logOut = async () => {
      if (await keycloakAnswers()) {
        // This leaves the page. A failure is answered with null, and never thrown. Anything else means
        // that the browser's Back button brought the page back.
        const left = await signoutRedirect({ post_logout_redirect_uri: ended.reason === 'idle' ? home + IDLE_RETURN : home })
        if ((left as unknown) !== null) return
      }
      setLogoutFailed(true)
      await removeUser()
    }
    setLoggingOut(true)
    void logOut().finally(() => setLoggingOut(false))
    // Once per ending: the functions are the same ones throughout.
    // eslint-disable-next-line react/exhaustive-deps
  }, [ended])

  if (ended) {
    const message = ended.inOtherTab && ended.reason === 'logout' ? 'Sesi Anda diakhiri di tab lain.' : END_MESSAGES[ended.reason]
    return <LoginCard message={message} warning={logoutFailed ? STILL_LOGGED_IN : null} busy={loggingOut} />
  }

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

/** `busy`: the logout is still on its way, and logging in now would abandon it. */
function LoginCard({ message, warning, busy }: { message: string | null; warning?: string | null; busy?: boolean }) {
  const auth = useAuth()
  const [failed, setFailed] = useState(false)
  const logIn = async () => {
    setFailed(false)
    const left = await auth.signinRedirect()
    if ((left as unknown) === null) setFailed(true)
  }
  return (
    <div style={{ minHeight: '100vh', display: 'grid', placeItems: 'center' }}>
      <Card style={{ width: 360, textAlign: 'center' }}>
        <Typography.Title level={3}>CBS Syariah</Typography.Title>
        <Typography.Paragraph type="secondary">Back office untuk staf bank</Typography.Paragraph>
        {message && <Alert type="info" title={message} style={{ marginBottom: 16, textAlign: 'left' }} />}
        {warning && <Alert type="warning" title={warning} style={{ marginBottom: 16, textAlign: 'left' }} />}
        {failed && (
          <Alert type="error" title="Layanan login tidak dapat dihubungi. Silakan coba lagi." style={{ marginBottom: 16, textAlign: 'left' }} />
        )}
        <Button type="primary" size="large" block disabled={busy} onClick={() => void logIn()}>
          Masuk
        </Button>
      </Card>
    </div>
  )
}
