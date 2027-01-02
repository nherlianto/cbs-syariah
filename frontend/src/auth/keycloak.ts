import { authority } from './oidcConfig.ts'

/**
 * Whether Keycloak answers now. The library keeps Keycloak's addresses after login, so by itself it would
 * send the browser to a service that is down, and nobody would learn that the session there is still open.
 */
export async function keycloakAnswers(): Promise<boolean> {
  try {
    const answer = await fetch(`${authority}/.well-known/openid-configuration`, {
      cache: 'no-store',
      signal: AbortSignal.timeout(5_000),
    })
    return answer.ok
  } catch {
    return false
  }
}
