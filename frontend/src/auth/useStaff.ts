import { useEffect, useState } from 'react'
import { useAuth } from 'react-oidc-context'

/** The logged-in staff member, as the backend sees them (GET /api/me). */
export type Staff = {
  username: string
  fullName: string
  branchCode: string
  roles: string[]
}

type StaffState =
  | { status: 'loading' }
  | { status: 'loaded'; staff: Staff }
  | { status: 'error'; message: string }

export function useStaff(): StaffState {
  const token = useAuth().user?.access_token
  const [state, setState] = useState<StaffState>({ status: 'loading' })

  useEffect(() => {
    if (!token) return
    const controller = new AbortController()
    fetch('/api/me', { headers: { Authorization: `Bearer ${token}` }, signal: controller.signal })
      .then(async (res) => {
        if (!res.ok) throw new Error(res.status === 401 ? 'Your account is not set up for the back office (missing branch?)' : `Server error ${res.status}`)
        setState({ status: 'loaded', staff: (await res.json()) as Staff })
      })
      .catch((e: unknown) => {
        if (!controller.signal.aborted) setState({ status: 'error', message: e instanceof Error ? e.message : String(e) })
      })
    return () => controller.abort()
  }, [token])

  return state
}
