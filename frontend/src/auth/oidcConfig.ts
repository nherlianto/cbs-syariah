import { InMemoryWebStorage, WebStorageStateStore } from 'oidc-client-ts'
import type { AuthProviderProps } from 'react-oidc-context'

const origin = window.location.origin

export const authority = import.meta.env.VITE_OIDC_AUTHORITY ?? 'http://localhost:8180/realms/cbs'

export const oidcConfig: AuthProviderProps = {
  authority,
  client_id: import.meta.env.VITE_OIDC_CLIENT_ID ?? 'cbs-backoffice',
  redirect_uri: `${origin}/`,
  post_logout_redirect_uri: `${origin}/`,
  scope: 'openid profile',
  // Tokens live only in memory, never in localStorage/sessionStorage. A page reload asks
  // Keycloak again, which returns straight away while the Keycloak session is alive.
  userStore: new WebStorageStateStore({ store: new InMemoryWebStorage() }),
  automaticSilentRenew: true,
  // Drop ?code=&state= from the address bar after the redirect back from Keycloak.
  onSigninCallback: () => window.history.replaceState({}, document.title, window.location.pathname),
}
