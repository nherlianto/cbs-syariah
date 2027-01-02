import { useSyncExternalStore } from 'react'
import { vi } from 'vitest'

/** What useAuth answers. Tests change it before rendering. */
export const auth = {
  isLoading: false,
  isAuthenticated: true,
  activeNavigator: undefined as string | undefined,
  error: undefined as Error | undefined,
  user: { access_token: 'token-1' } as { access_token: string } | undefined,
  signinRedirect: vi.fn(async () => {}),
  signoutRedirect: vi.fn(async (_args?: unknown) => {}),
  removeUser: vi.fn(async () => {}),
}

export function resetAuth() {
  Object.assign(auth, {
    isLoading: false,
    isAuthenticated: true,
    activeNavigator: undefined,
    error: undefined,
    user: { access_token: 'token-1' },
    signinRedirect: vi.fn(async () => {}),
    signoutRedirect: vi.fn(async () => {}),
    removeUser: vi.fn(async () => {}),
  })
}

const listeners = new Set<() => void>()
let snapshot = 0

/** Renders again whatever uses useAuth, as a renewed token does. */
export function authChanged() {
  snapshot++
  listeners.forEach((listener) => listener())
}

export function useFakeAuth() {
  useSyncExternalStore(
    (listener) => {
      listeners.add(listener)
      return () => listeners.delete(listener)
    },
    () => snapshot,
  )
  return auth
}
