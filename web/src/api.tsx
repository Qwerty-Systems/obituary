import { useAuth0 } from '@auth0/auth0-react'
import { useCallback, useEffect, useState } from 'react'

export type Call = <T = void>(path: string, method?: string, body?: unknown) => Promise<T>

/** Authenticated fetch. JSON in and out, except files (FormData in, Blob out). */
export function useApi(): Call {
  const { getAccessTokenSilently } = useAuth0()
  return useCallback(
    async <T,>(path: string, method = 'GET', body?: unknown): Promise<T> => {
      const token = await getAccessTokenSilently()
      const headers: Record<string, string> = { Authorization: `Bearer ${token}` }
      let payload: BodyInit | undefined
      if (body instanceof FormData) payload = body
      else if (body !== undefined) {
        headers['Content-Type'] = 'application/json'
        payload = JSON.stringify(body)
      }
      const res = await fetch(`/api${path}`, { method, headers, body: payload })
      if (!res.ok) {
        const problem = await res.json().catch(() => ({}))
        throw new Error(problem.detail || `Request failed (${res.status})`)
      }
      const type = res.headers.get('content-type') ?? ''
      if (type.includes('json')) return (await res.json()) as T
      if (type.startsWith('image/') || type.startsWith('video/') || type.includes('zip')) return (await res.blob()) as T
      return undefined as T
    },
    [getAccessTokenSilently],
  )
}

/** Load data once per path; call reload() after changes. */
export function useLoad<T>(path: string) {
  const call = useApi()
  const [data, setData] = useState<T>()
  const [error, setError] = useState('')
  const reload = useCallback(
    () => call<T>(path).then((d) => { setData(d); setError('') }, (e: Error) => setError(e.message)),
    [call, path],
  )
  useEffect(() => { void reload() }, [reload])
  return { data, error, reload }
}

/** Run an action, showing its failure or success message. */
export function useAction() {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [ok, setOk] = useState('')
  const run = async (action: () => Promise<unknown>, success = '') => {
    setBusy(true); setError(''); setOk('')
    try { await action(); setOk(success) }
    catch (e) { setError((e as Error).message) }
    finally { setBusy(false) }
  }
  const notice = <>
    {error && <p className="error" role="alert">{error}</p>}
    {ok && <p className="ok" role="status">{ok}</p>}
  </>
  return { run, busy, notice }
}
