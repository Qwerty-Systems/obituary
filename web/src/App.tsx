import { useAuth0 } from '@auth0/auth0-react'
import { lazy, Suspense } from 'react'
import { Link, Route, Routes } from 'react-router-dom'
import { useAction, useApi, useLoad } from './api'
import Account from './pages/Account'
import Dashboard from './pages/Dashboard'
import Editor from './pages/Editor'
import { Privacy, Terms } from './pages/Legal'
import type { Me } from './types'

const Admin = lazy(() => import('./admin/Admin'))

export default function App() {
  const { isAuthenticated, isLoading, loginWithRedirect, logout, error } = useAuth0()
  return (
    <Routes>
      <Route path="/terms" element={<Terms />} />
      <Route path="/privacy" element={<Privacy />} />
      <Route path="*" element={
        isLoading ? <main><p>Loading…</p></main>
          : isAuthenticated ? <SignedIn onSignOut={() => logout({ logoutParams: { returnTo: window.location.origin } })} />
            : <main>
              <h1>Digital Legacy</h1>
              <p>Create a memorial page, share it with one link or QR code, and keep their story safe.</p>
              {error && <p className="error">{error.message}</p>}
              <button onClick={() => loginWithRedirect()}>Sign in</button>
              <button className="ghost" onClick={() => loginWithRedirect({ authorizationParams: { screen_hint: 'signup' } })}>Create account</button>
              <p className="muted"><Link to="/terms">Terms</Link> · <Link to="/privacy">Privacy</Link></p>
            </main>
      } />
    </Routes>
  )
}

function SignedIn({ onSignOut }: { onSignOut: () => void }) {
  const me = useLoad<Me>('/me')
  const call = useApi()
  const action = useAction()
  if (me.error) return <main><p className="error">{me.error}</p><button onClick={onSignOut}>Sign out</button></main>
  if (!me.data) return <main><p>Loading…</p></main>
  if (!me.data.termsAcceptedAt) {
    return (
      <main>
        <h1>Before you start</h1>
        <p>Please read the <Link to="/terms" target="_blank">terms</Link> and <Link to="/privacy" target="_blank">privacy policy</Link>.</p>
        {action.notice}
        <button disabled={action.busy} onClick={() => action.run(async () => { await call('/me/accept-terms', 'POST'); await me.reload() })}>I accept</button>
        <button className="ghost" onClick={onSignOut}>Sign out</button>
      </main>
    )
  }
  return (
    <>
      <header className="bar">
        <Link to="/"><strong>Digital Legacy</strong></Link>
        <Link to="/account">Account</Link>
        {me.data.role !== 'FAMILY' && <Link to="/admin">Admin</Link>}
        <span className="grow" />
        <button className="ghost" onClick={onSignOut}>Sign out</button>
      </header>
      <main>
        <Suspense fallback={<p>Loading…</p>}>
          <Routes>
            <Route path="/" element={<Dashboard />} />
            <Route path="/memorials/:id" element={<Editor />} />
            <Route path="/account" element={<Account me={me.data} onSaved={me.reload} />} />
            <Route path="/admin" element={<Admin role={me.data.role} />} />
            <Route path="*" element={<p>Page not found.</p>} />
          </Routes>
        </Suspense>
      </main>
    </>
  )
}
