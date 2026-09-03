import { FormEvent, useMemo, useState } from 'react'

type ShortUrl = {
  id: number
  originalUrl: string
  shortCode: string
  createdAt: string
  expiresAt: string | null
  clickCount: number
}

type Session = {
  token: string
  name: string
  email: string
}

type LoginForm = {
  email: string
  password: string
}

type SignupForm = {
  name: string
  email: string
  password: string
}

type ApiError = { message?: string; error?: string }

const storageKey = 'url-shortener-session'

const formatDate = (value: string | null) => value
  ? new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' }).format(new Date(value))
  : 'Never'

const loadStoredSession = (): Session | null => {
  const raw = window.localStorage.getItem(storageKey)
  if (!raw) return null

  try {
    return JSON.parse(raw) as Session
  } catch {
    window.localStorage.removeItem(storageKey)
    return null
  }
}

async function getError(response: Response) {
  const body = await response.json().catch(() => ({})) as ApiError
  return body.message || body.error || 'Something went wrong. Please try again.'
}

export default function App() {
  const [mode, setMode] = useState<'login' | 'signup'>('signup')
  const [loginForm, setLoginForm] = useState<LoginForm>({ email: '', password: '' })
  const [signupForm, setSignupForm] = useState<SignupForm>({ name: '', email: '', password: '' })
  const [authError, setAuthError] = useState('')
  const [authLoading, setAuthLoading] = useState(false)
  const [session, setSession] = useState<Session | null>(() => loadStoredSession())

  const [originalUrl, setOriginalUrl] = useState('')
  const [expiresAt, setExpiresAt] = useState('')
  const [created, setCreated] = useState<ShortUrl | null>(null)
  const [lookup, setLookup] = useState('')
  const [stats, setStats] = useState<ShortUrl | null>(null)
  const [error, setError] = useState('')
  const [statsError, setStatsError] = useState('')
  const [loading, setLoading] = useState(false)
  const [lookingUp, setLookingUp] = useState(false)
  const [copied, setCopied] = useState(false)

  const shortLink = useMemo(() => created ? `${window.location.origin}/${created.shortCode}` : '', [created])

  const requireSession = (target: 'create' | 'stats') => {
    if (session) return true

    const message = target === 'create'
      ? 'Sign up or log in before creating a short URL.'
      : 'Log in to view stats for your links.'

    if (target === 'create') {
      setError(message)
    } else {
      setStatsError(message)
    }

    return false
  }

  const persistSession = (nextSession: Session) => {
    window.localStorage.setItem(storageKey, JSON.stringify(nextSession))
    setSession(nextSession)
  }

  const clearSession = () => {
    window.localStorage.removeItem(storageKey)
    setSession(null)
  }

  const authFetch = async (input: RequestInfo | URL, init: RequestInit = {}) => {
    const headers = new Headers(init.headers)
    if (session?.token) headers.set('Authorization', `Bearer ${session.token}`)
    return fetch(input, { ...init, headers })
  }

  const submitAuth = async (event: FormEvent) => {
    event.preventDefault()
    setAuthError('')
    setAuthLoading(true)

    try {
      const endpoint = mode === 'signup' ? '/api/auth/signup' : '/api/auth/login'
      const payload = mode === 'signup'
        ? signupForm
        : loginForm

      const response = await fetch(endpoint, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(payload),
      })

      if (!response.ok) {
        const message = await getError(response)
        throw new Error(response.status === 404
          ? 'Auth endpoint was not found. Restart the backend so /api/auth/signup and /api/auth/login are available.'
          : message)
      }

      const auth = await response.json() as Session
      persistSession(auth)
      setLoginForm({ email: '', password: '' })
      setSignupForm({ name: '', email: '', password: '' })
      setAuthError('')
      setError('')
      setStatsError('')
    } catch (cause) {
      setAuthError(cause instanceof Error ? cause.message : 'Authentication failed.')
    } finally {
      setAuthLoading(false)
    }
  }

  const createUrl = async (event: FormEvent) => {
    event.preventDefault()
    setError('')
    setCreated(null)

    if (!requireSession('create')) return

    setLoading(true)

    try {
      const response = await authFetch('/api/urls', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ originalUrl, ...(expiresAt ? { expiresAt: `${expiresAt}:00` } : {}) }),
      })

      if (!response.ok) {
        if (response.status === 401) clearSession()
        throw new Error(await getError(response))
      }

      setCreated(await response.json() as ShortUrl)
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Could not shorten this URL.')
    } finally {
      setLoading(false)
    }
  }

  const loadStats = async (event: FormEvent) => {
    event.preventDefault()
    const code = lookup.trim().split('/').filter(Boolean).pop() || ''
    setStatsError('')
    setStats(null)

    if (!requireSession('stats')) return

    setLookingUp(true)

    try {
      const response = await authFetch(`/api/urls/${encodeURIComponent(code)}/stats`)

      if (!response.ok) {
        if (response.status === 401) clearSession()
        throw new Error(await getError(response))
      }

      setStats(await response.json() as ShortUrl)
    } catch (cause) {
      setStatsError(cause instanceof Error ? cause.message : 'Could not find that short link.')
    } finally {
      setLookingUp(false)
    }
  }

  const copyLink = async () => {
    await navigator.clipboard.writeText(shortLink)
    setCopied(true)
    window.setTimeout(() => setCopied(false), 1800)
  }

  const logout = () => {
    clearSession()
    setLoginForm({ email: '', password: '' })
    setSignupForm({ name: '', email: '', password: '' })
    setCreated(null)
    setStats(null)
    setError('')
    setStatsError('')
    setAuthError('')
    setMode('login')
  }

  return <main>
    <nav>
      <a className="brand" href="/">short<span>ie</span></a>
      <div className="nav-meta">
        {session
          ? <>
              <span className="tag">Signed in as {session.email}</span>
              <button className="ghost" onClick={logout}>Log out</button>
            </>
          : <span className="tag">Sign in to create and manage links.</span>}
      </div>
    </nav>

    <section className="hero">
      <p className="eyebrow">A faster way to share</p>
      <h1>Make every link<br /><em>count.</em></h1>
      <p className="intro">Secure your short links with an account, keep creation private, and check stats with your own JWT-backed session.</p>
    </section>

    <section className="workspace" aria-label="URL tools">
      <article className="panel auth-panel">
        <div className="panel-heading">
          <div>
            <p className="eyebrow">Access</p>
            <h2>{session ? `Welcome back, ${session.name}` : 'Create your account'}</h2>
          </div>
          <span className="step">00</span>
        </div>

        {!session && <>
          <div className="auth-toggle">
            <button className={mode === 'signup' ? 'active' : ''} onClick={() => { setMode('signup'); setAuthError('') }} type="button">Sign up</button>
            <button className={mode === 'login' ? 'active' : ''} onClick={() => { setMode('login'); setAuthError('') }} type="button">Log in</button>
          </div>

          <form onSubmit={submitAuth} className="auth-form" key={mode}>
            {mode === 'signup' && <>
              <label htmlFor="name">Name</label>
              <input
                id="name"
                placeholder="Your name"
                value={signupForm.name}
                onChange={e => setSignupForm(current => ({ ...current, name: e.target.value }))}
                required
                autoComplete="name"
              />
            </>}
            <label htmlFor="email">Email</label>
            <input
              id="email"
              type="email"
              placeholder="you@example.com"
              value={mode === 'signup' ? signupForm.email : loginForm.email}
              onChange={e => mode === 'signup'
                ? setSignupForm(current => ({ ...current, email: e.target.value }))
                : setLoginForm(current => ({ ...current, email: e.target.value }))}
              required
              autoComplete="email"
            />
            <label htmlFor="password">Password</label>
            <input
              id="password"
              type="password"
              placeholder="At least 8 characters"
              value={mode === 'signup' ? signupForm.password : loginForm.password}
              onChange={e => mode === 'signup'
                ? setSignupForm(current => ({ ...current, password: e.target.value }))
                : setLoginForm(current => ({ ...current, password: e.target.value }))}
              required
              minLength={8}
              autoComplete={mode === 'signup' ? 'new-password' : 'current-password'}
            />
            <button className="primary full-width" disabled={authLoading}>{authLoading ? 'Please wait…' : mode === 'signup' ? 'Create account' : 'Log in'}</button>
          </form>
          {authError && <p className="message error" role="alert">{authError}</p>}
        </>}

        {session && <div className="session-card">
          <p className="session-title">JWT session active</p>
          <div className="result-meta">
            <span>{session.name}</span>
            <span>{session.email}</span>
          </div>
          <p className="hint">New links and stats requests now include your bearer token automatically.</p>
        </div>}
      </article>

      <div className="workspace-main">
      <article className="panel create-panel">
        <div className="panel-heading"><div><p className="eyebrow">New short link</p><h2>Drop in a long URL</h2></div><span className="step">01</span></div>
        <form onSubmit={createUrl}>
          <label htmlFor="url">Destination URL</label>
          <input id="url" type="url" placeholder="https://your-really-long-link.com" value={originalUrl} onChange={e => setOriginalUrl(e.target.value)} required />
          <div className="field-row"><div><label htmlFor="expires">Expires on <small>optional</small></label><input id="expires" type="datetime-local" value={expiresAt} onChange={e => setExpiresAt(e.target.value)} /></div><button className="primary action-button" disabled={loading}>{loading ? 'Creating…' : 'Shorten URL →'}</button></div>
        </form>
        {!session && <p className="hint">You can fill this form now. Signing in is only required when you submit.</p>}
        {error && <p className="message error" role="alert">{error}</p>}
        {created && <div className="result"><p>Your short link is ready</p><div className="short-link"><a href={shortLink}>{shortLink}</a><button onClick={copyLink}>{copied ? 'Copied!' : 'Copy'}</button></div><div className="result-meta"><span>Created {formatDate(created.createdAt)}</span><span>Expires {formatDate(created.expiresAt)}</span></div></div>}
      </article>

      <article className="panel stats-panel">
        <div className="panel-heading"><div><p className="eyebrow">Link insights</p><h2>Check performance</h2></div><span className="step">02</span></div>
        <form onSubmit={loadStats} className="lookup"><label htmlFor="lookup">Short code or link</label><div><input id="lookup" placeholder="e.g. aB3xY9" value={lookup} onChange={e => setLookup(e.target.value)} required /><button disabled={lookingUp}>{lookingUp ? 'Checking…' : 'View stats'}</button></div></form>
        {!session && <p className="hint">Stats are private. Enter a code now and sign in before checking it.</p>}
        {statsError && <p className="message error" role="alert">{statsError}</p>}
        {stats && <div className="stats-result"><div className="clicks"><strong>{stats.clickCount.toLocaleString()}</strong><span>total clicks</span></div><div className="stat-details"><p title={stats.originalUrl}>{stats.originalUrl}</p><span>Created {formatDate(stats.createdAt)}</span><span>Expires {formatDate(stats.expiresAt)}</span></div></div>}
        {!stats && !statsError && session && <p className="hint">Paste one of your short codes to see its destination, expiry, and total clicks.</p>}
      </article>
      </div>
    </section>

    <footer><span>Built for links that deserve a little less friction.</span><span>URL Shortener</span></footer>
  </main>
}
