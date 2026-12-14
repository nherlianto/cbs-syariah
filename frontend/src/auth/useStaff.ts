import { useEffect, useState } from 'react'
import { useAuth } from 'react-oidc-context'

/** The logged-in staff member, as the backend sees them (GET /api/me). */
export type Staff = {
  username: string
  fullName: string
  tenantId: string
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
        if (!res.ok) {
          if (res.status === 401) throw new Error('Your account is not set up for the back office (missing tenant or branch?)')
          if (res.status === 403) throw new Error('Platform Operators do not use the back office')
          throw new Error(`Server error ${res.status}`)
        }
        setState({ status: 'loaded', staff: (await res.json()) as Staff })
      })
      .catch((e: unknown) => {
        if (!controller.signal.aborted) setState({ status: 'error', message: e instanceof Error ? e.message : String(e) })
      })
    return () => controller.abort()
  }, [token])

  return state
}
