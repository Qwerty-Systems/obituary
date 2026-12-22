import { federation } from '@module-federation/vite'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// Three independently built apps: the shell (default), and the family and admin remotes.
const exposed: Record<string, string> = { family: './src/family/App.tsx', admin: './src/admin/Admin.tsx' }
const shared = Object.fromEntries(['react', 'react-dom', 'react-router-dom', '@auth0/auth0-react'].map((n) => [n, { singleton: true }]))
const remote = (name: string) => ({ type: 'module', name, entry: `/remotes/${name}/remoteEntry.js` })

export default defineConfig(({ mode }) => {
  const isRemote = mode in exposed
  return {
    base: isRemote ? `/remotes/${mode}/` : '/',
    plugins: [react(), federation({
      name: isRemote ? mode : 'shell',
      filename: 'remoteEntry.js',
      exposes: isRemote ? { './App': exposed[mode] } : {},
      remotes: isRemote ? {} : { family: remote('family'), admin: remote('admin') },
      shared,
      dts: false,
    })],
    build: { target: 'esnext', outDir: isRemote ? `dist/remotes/${mode}` : 'dist', rolldownOptions: isRemote ? { input: exposed[mode] } : {} },
    preview: { proxy: { '/api': 'http://localhost:8080', '/m': 'http://localhost:8080' } },
  }
})
