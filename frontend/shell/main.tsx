import { Auth0Provider } from '@auth0/auth0-react'
import { createRoot } from 'react-dom/client'
import { BrowserRouter } from 'react-router-dom'
import App from './App'
import '../shared/styles.css'

const root = createRoot(document.getElementById('root')!)

async function load(attempt = 1): Promise<void> {
  try {
    const response = await fetch('/api/public/config', { cache: 'no-store' })
    if (!response.ok) throw new Error(`Configuration request failed (${response.status})`)
    const config = await response.json() as { domain: string; clientId: string; audience: string }
    if (!config.domain || !config.clientId) {
      root.render(<main className="app-main"><p className="error">Sign-in is not configured. Set AUTH0_DOMAIN and AUTH0_CLIENT_ID.</p></main>)
      return
    }
    root.render(
      // Refresh tokens keep people signed in without third-party cookies.
      <Auth0Provider domain={config.domain} clientId={config.clientId} useRefreshTokens cacheLocation="localstorage"
        authorizationParams={{ redirect_uri: window.location.origin, audience: config.audience, scope: 'openid profile email offline_access' }}>
        <BrowserRouter><App /></BrowserRouter>
      </Auth0Provider>,
    )
  } catch (error) {
    if (attempt < 3) {
      await new Promise((resolve) => setTimeout(resolve, 500 * attempt))
      return load(attempt + 1)
    }
    root.render(
      <main className="app-main">
        <section className="card" style={{ maxWidth: '42rem', margin: '12vh auto', textAlign: 'center' }}>
          <h1>Digital Legacy is temporarily unavailable</h1>
          <p className="error">We could not load the application configuration. Check that the local API and Kong gateway are running.</p>
          <p className="muted">{error instanceof Error ? error.message : 'Unknown configuration error'}</p>
          <button onClick={() => { root.render(<main className="app-main"><p className="muted" role="status">Retrying…</p></main>); void load() }}>Retry</button>
        </section>
      </main>,
    )
  }
}

void load()
