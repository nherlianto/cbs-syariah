import { useCallback, useEffect, useRef } from 'react'
import { useAuth } from 'react-oidc-context'
import { useSession } from '../auth/session.ts'

/** An existing customer who is, or may be, the same person: all the API says about them. */
export type CustomerMatch = { cifNumber: string; homeBranchCode: string }

/** What the backend adds to a refusal. The English text in it is for developers and is never shown. */
type Problem = {
  code?: string
  errors?: Record<string, string>
  existing?: CustomerMatch[]
  requestStatus?: string
}

/** An answer that is not a success; `status` is 0 when there was no answer at all. */
export class ApiError extends Error {
  readonly status: number
  readonly code: string | undefined
  /** The names of the fields that were refused. */
  readonly fields: string[]
  readonly existing: CustomerMatch[]
  readonly requestStatus: string | undefined

  constructor(status: number, problem: Problem = {}) {
    super(`API error ${status} ${problem.code ?? ''}`.trim())
    this.status = status
    this.code = problem.code
    this.fields = Object.keys(problem.errors ?? {})
    this.existing = problem.existing ?? []
    this.requestStatus = problem.requestStatus
  }
}

export type ApiOptions = {
  method?: 'GET' | 'POST' | 'PUT'
  body?: unknown
  signal?: AbortSignal
  /** The caller explains a 401 itself; otherwise it ends the session. */
  keepSessionOn401?: boolean
}

export type Api = <T>(path: string, options?: ApiOptions) => Promise<T>

/** Calls the backend as the logged-in staff member. The only place that uses fetch. */
export function useApi(): Api {
  const token = useAuth().user?.access_token
  const { end } = useSession()
  // The token is renewed every few minutes, which must not make the screens load again.
  const latest = useRef(token)
  useEffect(() => {
    latest.current = token
  }, [token])

  return useCallback(
    async <T>(path: string, { method = 'GET', body, signal, keepSessionOn401 }: ApiOptions = {}) => {
      const headers: Record<string, string> = { Authorization: `Bearer ${latest.current}` }
      if (body !== undefined) headers['Content-Type'] = 'application/json'
      let response: Response
      try {
        response = await fetch(path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body), signal })
        if (response.ok) return (await response.json()) as T
      } catch {
        throw new ApiError(0)
      }
      if (response.status === 401 && !keepSessionOn401) end('expired')
      throw new ApiError(response.status, await readProblem(response))
    },
    [end],
  )
}

async function readProblem(response: Response): Promise<Problem> {
  try {
    const problem: unknown = await response.json()
    return typeof problem === 'object' && problem !== null ? (problem as Problem) : {}
  } catch {
    return {}
  }
}
