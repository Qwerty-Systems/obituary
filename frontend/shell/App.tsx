import { useAuth0 } from '@auth0/auth0-react'
import { lazy, Suspense } from 'react'
import { Link, Route, Routes } from 'react-router-dom'
import { useAction, useApi, useLoad } from '../shared/api'
import Landing from './Landing'
import { Privacy, Terms } from './Legal'
import RemoteBoundary from './RemoteBoundary'
import type { Me } from '../shared/types'

const Family = lazy(() => import('family/App'))
const Admin = lazy(() => import('admin/App'))

export default function App() {
  const { isAuthenticated, isLoading, loginWithRedirect, logout, error } = useAuth0()
  return (
    <Routes>
      <Route path="/terms" element={<Terms />} />
      <Route path="/privacy" element={<Privacy />} />
      <Route path="*" element={
        isLoading ? <main className="app-main"><p className="muted" role="status">Loading Digital Legacy…</p></main>
          : isAuthenticated ? <SignedIn onSignOut={() => logout({ logoutParams: { returnTo: window.location.origin } })} />
            : <Landing error={error?.message} onSignIn={() => loginWithRedirect()}
              onSignUp={() => loginWithRedirect({ authorizationParams: { screen_hint: 'signup' } })} />
      } />
    </Routes>
  )
}

function SignedIn({ onSignOut }: { onSignOut: () => void }) {
  const me = useLoad<Me>('/me')
  const call = useApi()
  const action = useAction()
  if (me.error) return <main className="app-main"><p className="error">{me.error}</p><button onClick={onSignOut}>Sign out</button></main>
  if (!me.data) return <main className="app-main"><p className="muted" role="status">Preparing your workspace…</p></main>
  if (!me.data.termsAcceptedAt) {
    return (
      <main className="app-main">
        <section className="card" style={{ maxWidth: '44rem', margin: '10vh auto' }}>
          <p className="muted">One quick step</p>
          <h1>Before you start</h1>
          <p>Please read the <Link to="/terms" target="_blank">terms</Link> and <Link to="/privacy" target="_blank">privacy policy</Link>.</p>
          {action.notice}
          <button disabled={action.busy} onClick={() => action.run(async () => { await call('/me/accept-terms', 'POST'); await me.reload() })}>I accept and continue</button>
          <button className="ghost" onClick={onSignOut}>Sign out</button>
        </section>
      </main>
    )
  }
  return (
    <>
      <header className="bar">
        <Link to="/"><strong>Digital Legacy</strong></Link>
        <Link to="/">Memorials</Link>
        <Link to="/account">Account</Link>
        {me.data.role !== 'FAMILY' && <Link to="/admin">Administration</Link>}
        <span className="grow" />
        <button className="ghost" onClick={onSignOut} aria-label="Sign out">Sign out</button>
      </header>
      <main className="app-main">
        <Routes>
          <Route path="/admin/*" element={<RemoteBoundary key="admin"><Suspense fallback={<p>Loading…</p>}><Admin role={me.data.role} /></Suspense></RemoteBoundary>} />
          <Route path="*" element={<RemoteBoundary key="family"><Suspense fallback={<p>Loading…</p>}><Family me={me.data} onSaved={me.reload} /></Suspense></RemoteBoundary>} />
        </Routes>
      </main>
    </>
  )
}
