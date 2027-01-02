import '@testing-library/jest-dom/vitest'
import { cleanup } from '@testing-library/react'
import { afterEach, beforeEach, expect, vi } from 'vitest'
import { resetAuth } from './auth.ts'
import { expectNoUnexpectedCalls, keycloak, onlyKeycloak } from './backend.ts'
import { FakeChannel, resetChannels } from './channel.ts'

vi.mock('react-oidc-context', async () => {
  const { useFakeAuth } = await import('./auth.ts')
  return { useAuth: useFakeAuth }
})

// jsdom never reports that an animation has ended, so nothing would finish opening or closing.
vi.mock('../theme.ts', () => ({ theme: { token: { motion: false } } }))

// What Ant Design needs and jsdom lacks.
globalThis.ResizeObserver ??= class {
  observe() {}
  unobserve() {}
  disconnect() {}
}
window.matchMedia ??= (query: string) =>
  ({ matches: false, media: query, addListener() {}, removeListener() {}, addEventListener() {}, removeEventListener() {} }) as never
const computedStyle = window.getComputedStyle.bind(window)
window.getComputedStyle = (element) => computedStyle(element)
window.scrollTo = () => {}
Element.prototype.scrollIntoView = () => {}

// Issue #39, R26 and R29: in every test, nothing is logged (Ant Design reports deprecated settings that
// way) and nothing is stored in the browser.
const METHODS = ['debug', 'log', 'info', 'warn', 'error'] as const
let logged: unknown[][]
let stored: string[]

beforeEach(() => {
  logged = []
  stored = []
  for (const method of METHODS) vi.spyOn(console, method).mockImplementation((...args: unknown[]) => void logged.push(args))
  vi.spyOn(Storage.prototype, 'setItem').mockImplementation((key: string) => void stored.push(key))
  resetAuth()
  resetChannels()
  keycloak.up = true
  onlyKeycloak()
  vi.stubGlobal('BroadcastChannel', FakeChannel)
  window.history.replaceState(null, '', '/')
})

afterEach(() => {
  cleanup()
  vi.useRealTimers()
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
  expect(logged, 'logged to the console').toEqual([])
  expect(stored, 'written to browser storage').toEqual([])
  expect(document.cookie, 'cookies').toBe('')
  expectNoUnexpectedCalls()
})
