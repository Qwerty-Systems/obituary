import { Route, Routes } from 'react-router-dom'
import Account from './pages/Account'
import Dashboard from './pages/Dashboard'
import Editor from './pages/Editor'
import type { Me } from '../shared/types'

export default function Family({ me, onSaved }: { me: Me; onSaved: () => Promise<unknown> }) {
  return (
    <Routes>
      <Route path="/" element={<Dashboard />} />
      <Route path="/memorials/:id" element={<Editor />} />
      <Route path="/account" element={<Account me={me} onSaved={onSaved} />} />
      <Route path="*" element={<p>Page not found.</p>} />
    </Routes>
  )
}
