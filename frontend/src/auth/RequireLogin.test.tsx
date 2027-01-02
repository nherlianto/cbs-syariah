import { act, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test, vi } from 'vitest'
import App from '../App.tsx'
import { open } from '../test/app.tsx'
import { auth, authChanged, unreachable } from '../test/auth.ts'
import { backend } from '../test/backend.ts'
import { FakeChannel } from '../test/channel.ts'
import { page, staff } from '../test/data.ts'

test('someone who is not logged in gets the login screen, in Indonesian', async () => {
  Object.assign(auth, { isAuthenticated: false, user: undefined })
  render(<App />)
  expect(screen.getByText('Back office untuk staf bank')).toBeVisible()
  await userEvent.click(screen.getByRole('button', { name: 'Masuk' }))
  expect(auth.signinRedirect).toHaveBeenCalledOnce()
})

test('coming back from a logout for inactivity says why', () => {
  Object.assign(auth, { isAuthenticated: false, user: undefined })
  window.history.replaceState(null, '', '/?keluar=tidak-aktif')
  render(<App />)
  expect(screen.getByText(/tidak ada aktivitas selama 15 menit/)).toBeVisible()
})

test('a login in progress is shown as such', () => {
  Object.assign(auth, { isAuthenticated: false, isLoading: true })
  render(<App />)
  expect(screen.getByText('Memproses…')).toBeInTheDocument()
})

test('a login that failed can be tried again, without the error text of Keycloak', async () => {
  Object.assign(auth, { isAuthenticated: false, error: new Error('invalid_grant') })
  render(<App />)
  expect(screen.getByText('Gagal masuk')).toBeVisible()
  expect(document.body).not.toHaveTextContent('invalid_grant')
  await userEvent.click(screen.getByRole('button', { name: 'Coba lagi' }))
  expect(auth.signinRedirect).toHaveBeenCalledOnce()
})

test('a renewal that fails in the background keeps the screen', async () => {
  await open('/customers', staff(['TELLER']))
  await userEvent.type(screen.getByLabelText('Huruf awal nama'), 'Nasabah')
  auth.error = new Error('renewal failed')
  act(authChanged)
  expect(screen.getByLabelText('Huruf awal nama')).toHaveValue('Nasabah')
})

test('a 401 ends the session and says so', async () => {
  await open('/approvals', staff(['HQ']), { 'GET /api/approvals': { status: 401, body: '' } })
  expect(await screen.findByText('Sesi Anda telah berakhir. Silakan masuk lagi.')).toBeVisible()
  expect(auth.removeUser).toHaveBeenCalledOnce()
  await userEvent.click(screen.getByRole('button', { name: 'Masuk' }))
  expect(auth.signinRedirect).toHaveBeenCalledOnce()
})

test.each([
  [401, /belum disiapkan untuk back office/],
  [403, 'Operator platform tidak memakai back office.'],
  [500, 'Server sedang bermasalah. Silakan coba lagi.'],
])('when the staff member cannot be loaded (%i), it says why and can be tried again', async (status, text) => {
  const api = backend({
    'GET /api/me': [{ status, body: { detail: 'English text' } }, { body: staff(['DPS']) }],
    'GET /api/approvals': { body: page([]) },
  })
  render(<App />)
  expect(await screen.findByText(text)).toBeVisible()
  expect(document.body).not.toHaveTextContent('English text')
  await userEvent.click(screen.getByRole('button', { name: 'Coba lagi' }))
  expect(await screen.findByRole('menu')).toBeVisible()
  expect(api.to('GET /api/me')).toHaveLength(2)
})

test('a renewed token is used, and loads nothing again', async () => {
  const api = await open('/customers', staff(['TELLER']), {
    'POST /api/customers/search': { body: page([]) },
  })
  auth.user = { access_token: 'token-2' }
  act(authChanged)
  await userEvent.type(screen.getByLabelText('Huruf awal nama'), 'Nasabah')
  await userEvent.click(screen.getByRole('button', { name: 'Cari' }))
  await screen.findByText(/Tidak ada nasabah yang cocok/)
  expect(api.calls.map((c) => [c.path, c.token])).toEqual([
    ['/api/me', 'Bearer token-1'],
    ['/api/customers/search', 'Bearer token-2'],
  ])
})

test('logging in again says so when Keycloak cannot be reached', async () => {
  await open('/approvals', staff(['HQ']), { 'GET /api/approvals': { status: 401, body: '' } })
  await screen.findByText(/Sesi Anda telah berakhir/)
  auth.signinRedirect = vi.fn(unreachable)
  act(authChanged)
  await userEvent.click(screen.getByRole('button', { name: 'Masuk' }))
  expect(await screen.findByText(/Layanan login tidak dapat dihubungi/)).toBeVisible()
})

test.each([
  ['logout', 'Sesi Anda diakhiri di tab lain.'],
  ['idle', /tidak ada aktivitas selama 15 menit/],
])('a session that ended in another tab (%s) clears this one, which leaves Keycloak to that tab', async (reason, text) => {
  await open('/customers', staff(['TELLER']))
  act(() => new FakeChannel('cbs-session').postMessage(reason))
  expect(screen.getByText(text)).toBeVisible()
  expect(screen.queryByRole('menu')).not.toBeInTheDocument()
  expect(auth.removeUser).toHaveBeenCalledOnce()
  expect(auth.signoutRedirect).not.toHaveBeenCalled()
})

test('logging out here is told to the other tabs', async () => {
  const heard = vi.fn()
  new FakeChannel('cbs-session').onmessage = ({ data }) => heard(data)
  await open('/customers', staff(['TELLER']))
  await userEvent.click(screen.getByRole('button', { name: 'Keluar' }))
  await vi.waitFor(() => expect(heard).toHaveBeenCalledExactlyOnceWith('logout'))
})

test('coming back with the Back button after logging out does not say that it failed', async () => {
  auth.signoutRedirect = vi.fn(async () => undefined) as never
  await open('/customers', staff(['TELLER']))
  await userEvent.click(screen.getByRole('button', { name: 'Keluar' }))
  await vi.waitFor(() => expect(auth.signoutRedirect).toHaveBeenCalledOnce())
  await act(async () => {})
  expect(screen.queryByText(/mungkin belum keluar/)).not.toBeInTheDocument()
})

test('logging in waits until logging out has ended', async () => {
  let answer: (value: null) => void = () => {}
  auth.signoutRedirect = vi.fn(() => new Promise<null>((resolve) => (answer = resolve)))
  await open('/customers', staff(['TELLER']))
  await userEvent.click(screen.getByRole('button', { name: 'Keluar' }))
  expect(await screen.findByRole('button', { name: 'Masuk' })).toBeDisabled()
  await vi.waitFor(() => expect(auth.signoutRedirect).toHaveBeenCalledOnce())
  await act(async () => answer(null))
  expect(screen.getByRole('button', { name: 'Masuk' })).toBeEnabled()
})
