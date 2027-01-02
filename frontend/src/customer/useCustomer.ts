import { useEffect, useState } from 'react'
import { ApiError, useApi } from '../api/client.ts'
import { messageFor } from '../api/messages.ts'
import { CIF_NUMBER, type Cif } from './types.ts'

type State = { status: 'loading' } | { status: 'loaded'; customer: Cif } | { status: 'error'; message: string }

const NOT_FOUND = 'Nasabah dengan nomor CIF ini tidak ditemukan, atau terdaftar di cabang lain.'

/** Loads one customer, of either type; each load is a view in the audit log. Give the component a key per CIF number. */
export function useCustomer(cifNumber: string): State {
  const api = useApi()
  const valid = CIF_NUMBER.test(cifNumber)
  const [state, setState] = useState<State>({ status: 'loading' })

  useEffect(() => {
    if (!valid) return
    const controller = new AbortController()
    api<Cif>(`/api/customers/${cifNumber}`, { signal: controller.signal })
      .then((customer) => setState({ status: 'loaded', customer }))
      .catch((e: unknown) => {
        if (controller.signal.aborted) return
        setState({ status: 'error', message: e instanceof ApiError && e.status === 404 ? NOT_FOUND : messageFor(e) })
      })
    return () => controller.abort()
  }, [api, cifNumber, valid])

  return valid ? state : { status: 'error', message: NOT_FOUND }
}
