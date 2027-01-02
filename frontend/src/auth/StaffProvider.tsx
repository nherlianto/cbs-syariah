import { Button, Result, Spin } from 'antd'
import { useEffect, useState, type ReactNode } from 'react'
import { ApiError, useApi } from '../api/client.ts'
import { messageFor } from '../api/messages.ts'
import { useSession } from './session.ts'
import { StaffContext, type Staff } from './useStaff.ts'

type State = { status: 'loading' } | { status: 'loaded'; staff: Staff } | { status: 'error'; message: string }

/** Loads who is logged in once, and renders children when that is a staff member of a tenant. */
export function StaffProvider({ children }: { children: ReactNode }) {
  const api = useApi()
  const { end } = useSession()
  const [state, setState] = useState<State>({ status: 'loading' })
  const [attempt, setAttempt] = useState(0)

  useEffect(() => {
    const controller = new AbortController()
    api<Staff>('/api/me', { signal: controller.signal, keepSessionOn401: true })
      .then((staff) => setState({ status: 'loaded', staff }))
      .catch((e: unknown) => {
        if (!controller.signal.aborted) setState({ status: 'error', message: explain(e) })
      })
    return () => controller.abort()
  }, [api, attempt])

  if (state.status === 'loading') return <Spin fullscreen description="Memuat…" />
  if (state.status === 'error') {
    const retry = () => {
      setState({ status: 'loading' })
      setAttempt((n) => n + 1)
    }
    return (
      <Result
        status="error"
        title="Back office tidak dapat dibuka"
        subTitle={state.message}
        extra={[
          <Button key="retry" type="primary" onClick={retry}>
            Coba lagi
          </Button>,
          <Button key="logout" onClick={() => end('logout')}>
            Keluar
          </Button>,
        ]}
      />
    )
  }
  return <StaffContext value={state.staff}>{children}</StaffContext>
}

function explain(error: unknown): string {
  if (error instanceof ApiError && error.status === 401) {
    return 'Akun Anda belum disiapkan untuk back office: bank atau cabangnya belum diisi. Hubungi kantor pusat.'
  }
  if (error instanceof ApiError && error.status === 403) return 'Operator platform tidak memakai back office.'
  return messageFor(error)
}
