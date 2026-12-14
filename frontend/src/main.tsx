import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { AuthProvider } from 'react-oidc-context'
import './index.css'
import App from './App.tsx'
import { oidcConfig } from './auth/oidcConfig.ts'
import { RequireLogin } from './auth/RequireLogin.tsx'

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <AuthProvider {...oidcConfig}>
      <RequireLogin>
        <App />
      </RequireLogin>
    </AuthProvider>
  </StrictMode>,
)
