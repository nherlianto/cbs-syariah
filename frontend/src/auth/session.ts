import { createContext, useContext } from 'react'

/** Why a session ended: inactivity, a login the backend no longer accepts, or the Log out button. */
export type EndReason = 'idle' | 'expired' | 'logout'

/** Tells the other tabs of this browser, which share the Keycloak session, that it ended and why. */
export const SESSION_CHANNEL = 'cbs-session'

export type Session = {
  /** Clears the screen and everything held in memory, then shows the login screen. */
  end: (reason: EndReason) => void
}

export const SessionContext = createContext<Session | null>(null)

export function useSession(): Session {
  const session = useContext(SessionContext)
  if (!session) throw new Error('useSession needs RequireLogin around it')
  return session
}
