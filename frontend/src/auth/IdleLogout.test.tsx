import { act, fireEvent, render, screen } from '@testing-library/react'
import { beforeEach, expect, test, vi } from 'vitest'
import App from '../App.tsx'
import { auth, unreachable } from '../test/auth.ts'
import { backend, keycloak } from '../test/backend.ts'
import { FakeChannel } from '../test/channel.ts'
import { staff } from '../test/data.ts'
import { IdleLogout } from './IdleLogout.tsx'
import { RequireLogin } from './RequireLogin.tsx'

const MINUTE = 60_000

beforeEach(() => {
  vi.useFakeTimers()
})

const open = () =>
  render(
    <RequireLogin>
      <IdleLogout />
      <p>data nasabah</p>
    </RequireLogin>,
  )
const pass = (ms: number) => act(async () => void (await vi.advanceTimersByTimeAsync(ms)))
/** The clock moves on without any timer running, as when the computer sleeps. */
const sleep = (ms: number) => vi.setSystemTime(Date.now() + ms)
const warned = () => screen.queryByText('Anda masih di sana?') !== null
const loggedOut = () => screen.queryByText('data nasabah') === null

test('warns after 14 minutes and logs out after 15', async () => {
  open()
  await pass(14 * MINUTE - 1000)
  expect(warned()).toBe(false)
  await pass(1000)
  expect(screen.getByRole('dialog')).toHaveTextContent('dalam 60 detik')
  await pass(MINUTE - 1000)
  expect(loggedOut()).toBe(false)
  await pass(1000)
  expect(loggedOut()).toBe(true)
  expect(screen.getByText(/tidak ada aktivitas selama 15 menit/)).toBeVisible()
  expect(auth.signoutRedirect).toHaveBeenCalledExactlyOnceWith({
    post_logout_redirect_uri: 'http://localhost:3000/?keluar=tidak-aktif',
  })
})

test.each([
  ['a key press', () => fireEvent.keyDown(document.body, { key: 'a' })],
  ['a click', () => fireEvent.pointerDown(document.body)],
  ['a scroll', () => fireEvent.scroll(document.body)],
])('%s starts the time again, also during the warning', async (_, activity) => {
  open()
  await pass(14 * MINUTE + 30_000)
  expect(warned()).toBe(true)
  activity()
  await pass(14 * MINUTE - 1000)
  expect(loggedOut()).toBe(false)
  await pass(MINUTE + 1000)
  expect(loggedOut()).toBe(true)
})

test('moving the mouse is not activity', async () => {
  open()
  await pass(10 * MINUTE)
  fireEvent.mouseMove(document.body)
  await pass(5 * MINUTE)
  expect(loggedOut()).toBe(true)
})

test('activity in another tab keeps this one', async () => {
  open()
  const other = new FakeChannel('cbs-activity')
  await pass(14 * MINUTE)
  other.postMessage('active')
  await pass(14 * MINUTE)
  expect(loggedOut()).toBe(false)
})

test('activity here is told to the other tabs', async () => {
  open()
  const heard = vi.fn()
  new FakeChannel('cbs-activity').onmessage = heard
  await pass(5000)
  fireEvent.keyDown(document.body, { key: 'a' })
  expect(heard).toHaveBeenCalledOnce()
})

test('a computer that slept past the limit logs out, whatever wakes it', async () => {
  open()
  sleep(20 * MINUTE)
  await act(async () => void fireEvent.keyDown(document.body, { key: 'a' }))
  expect(loggedOut()).toBe(true)
})

test('a tab that is shown again after the limit logs out at once', async () => {
  open()
  sleep(20 * MINUTE)
  await act(async () => void document.dispatchEvent(new Event('visibilitychange')))
  expect(loggedOut()).toBe(true)
})

test.each([
  ['does not answer', () => void (keycloak.up = false)],
  ['fails while logging out', () => void (auth.signoutRedirect = vi.fn(unreachable))],
])('when Keycloak %s, the login is dropped, the screen cleared and the open session told', async (_, fail) => {
  fail()
  open()
  await pass(15 * MINUTE)
  expect(loggedOut()).toBe(true)
  expect(auth.removeUser).toHaveBeenCalledOnce()
  expect(screen.getByText(/mungkin belum keluar/)).toBeVisible()
})

test('the whole application is logged out, and a half-filled form does not ask to stay', async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true })
  backend({ 'GET /api/me': { body: staff(['TELLER']) } })
  window.history.replaceState(null, '', '/customers/new')
  render(<App />)
  fireEvent.change(await screen.findByLabelText('Nama lengkap'), { target: { value: 'Nasabah Uji' } })
  const asksToStay = () => !window.dispatchEvent(new Event('beforeunload', { cancelable: true }))
  expect(asksToStay()).toBe(true)
  let askedOnLeaving: boolean | undefined
  auth.signoutRedirect = vi.fn(() => {
    askedOnLeaving = asksToStay()
    return new Promise<null>(() => {})
  })
  await pass(15 * MINUTE + 1000)
  expect(screen.getByText(/tidak ada aktivitas selama 15 menit/)).toBeVisible()
  expect(screen.queryByLabelText('Nama lengkap')).not.toBeInTheDocument()
  expect(askedOnLeaving).toBe(false)
})

test('nobody is sent to a Keycloak that does not answer', async () => {
  keycloak.up = false
  open()
  await pass(15 * MINUTE)
  expect(auth.signoutRedirect).not.toHaveBeenCalled()
})
