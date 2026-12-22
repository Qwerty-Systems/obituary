import { Auth0Provider } from '@auth0/auth0-react'
import { createRoot } from 'react-dom/client'
import { BrowserRouter } from 'react-router-dom'
import App from './App'
import '../shared/styles.css'

const root = createRoot(document.getElementById('root')!)

fetch('/api/public/config')
  .then((r) => r.json())
  .then((config: { domain: string; clientId: string; audience: string }) => {
    if (!config.domain || !config.clientId) {
      root.render(<main><p className="error">Sign-in is not configured. Set AUTH0_DOMAIN and AUTH0_CLIENT_ID.</p></main>)
      return
    }
    root.render(
      // Refresh tokens keep people signed in without third-party cookies.
      <Auth0Provider domain={config.domain} clientId={config.clientId} useRefreshTokens cacheLocation="localstorage"
        authorizationParams={{ redirect_uri: window.location.origin, audience: config.audience, scope: 'openid profile email offline_access' }}>
        <BrowserRouter><App /></BrowserRouter>
      </Auth0Provider>,
    )
  })
  .catch(() => root.render(<main><p className="error">The service is unavailable. Try again shortly.</p></main>))
