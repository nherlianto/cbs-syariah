import { render, screen } from '@testing-library/react'
import App from '../App.tsx'
import type { Staff } from '../auth/useStaff.ts'
import { backend } from './backend.ts'

type Routes = Parameters<typeof backend>[0]

/** Opens the whole application at an address, as this staff member, and waits for its first screen. */
export async function open(path: string, staff: Staff, routes: Routes = {}) {
  const api = backend({ 'GET /api/me': { body: staff }, ...routes })
  window.history.replaceState(null, '', path)
  render(<App />)
  await screen.findByRole('button', { name: 'Keluar' })
  return api
}
