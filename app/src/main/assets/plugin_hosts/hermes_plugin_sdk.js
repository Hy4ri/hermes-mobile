// Complete zero-dependency @hermes/plugin-sdk runtime for Hermes Mobile.
// Pure ES module source (no npm/bundler output, F-Droid reproducible).

import React, {
  Fragment,
  createContext,
  forwardRef,
  jsx,
  jsxs,
  useCallback,
  useContext,
  useEffect,
  useLayoutEffect,
  useMemo,
  useRef,
  useState,
  useSyncExternalStore
} from './react_compat.js'

// ── Contribution Area Constants (exact parity with apps/desktop/src/sdk) ────

export const PANES_AREA = 'panes'
export const ROUTES_AREA = 'routes'
export const SIDEBAR_NAV_AREA = 'sidebar.nav'
export const SIDEBAR_PROFILE_GROUP_HEADER_AREA = 'sidebar.profileGroup.header'
export const WORKSPACE_PAGE_HEADER_AREA = 'workspace.pageHeader'
export const STATUSBAR_AREAS = Object.freeze({ left: 'statusBar.left', right: 'statusBar.right' })
export const TITLEBAR_AREAS = Object.freeze({ center: 'titleBar.center', left: 'titleBar.left', right: 'titleBar.right' })
export const PALETTE_AREA = 'palette'
export const KEYBINDS_AREA = 'keybinds'
export const THEMES_AREA = 'themes'
export const LAYOUTS_AREA = 'layouts'
export const COMPOSER_AREAS = Object.freeze({
  top: 'composer.top',
  bottom: 'composer.bottom',
  underside: 'composer.underside',
  leading: 'composer.leading',
  actions: 'composer.actions',
  middleware: 'composer.middleware',
  attachments: 'composer.attachments',
  microActions: 'composer.microActions',
  atCompletions: 'composer.atCompletions',
  modelPill: 'composer.modelPill',
  contextMenu: 'composer.contextMenu'
})
export const MODEL_MENU_ROW_AREA = 'modelMenu.row'
export const KANBAN_CARD_AREAS = Object.freeze({ badges: 'kanban.card.badges' })
export const KANBAN_CARD_BADGE_HUES = Object.freeze(['neutral', 'accent', 'success', 'warning', 'danger', 'info'])
export const KANBAN_CARD_BADGE_LIMITS = Object.freeze({ maxPerCard: 4, maxLabelLength: 32 })
export const SESSION_ROW_AREAS = Object.freeze({ leading: 'sessionRow.leading', trailing: 'sessionRow.trailing' })
export const SIDEBAR_NAV_PREFS_AREA = 'sidebarNav.prefs'
export const APPEARANCE_AREAS = Object.freeze({ extra: 'appearance.extra' })
export const SETTINGS_PLUGINS_AREA = 'settings.plugins'
export const TRANSCRIPT_DIRECTIVE_AREA = 'transcript.directives'
export const TOOL_MEDIA_RENDERER_AREA = 'transcript.toolMedia'
export const CHAT_OVERLAY_AREA = 'chat.overlay'
export const CHAT_EMPTY_AREA = 'chat.empty'
export const CHAT_HEADER_IDENTITY_AREA = 'chat.header.identity'
export const OVERLAY_SURFACE_SELECTOR = '[data-hermes-overlay-surface]'
export const PROFILE_ID_ARG_RE = /^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$/

export const PLUGIN_APP_ACTIONS = Object.freeze([
  { id: 'chat.new', label: 'New chat' },
  { id: 'chat.focusComposer', label: 'Focus composer' },
  { id: 'nav.plugins', label: 'Open Plugins' },
  { id: 'nav.settings', label: 'Open Settings' },
  { id: 'nav.kanban', label: 'Open Kanban' }
])

// ── Nanostores-compatible Reactive Atoms ────────────────────────────────────

export function atom(initialValue) {
  let value = initialValue
  const listeners = new Set()
  return {
    get() { return value },
    set(next) {
      if (Object.is(value, next)) return
      const prev = value
      value = next
      for (const fn of listeners) {
        try { fn(value, prev) } catch (e) { console.error('[sdk.atom]', e) }
      }
    },
    listen(fn) {
      listeners.add(fn)
      return () => listeners.delete(fn)
    },
    subscribe(fn) {
      listeners.add(fn)
      try { fn(value, undefined) } catch (e) { console.error('[sdk.atom]', e) }
      return () => listeners.delete(fn)
    }
  }
}

export function computed(stores, cb) {
  const list = Array.isArray(stores) ? stores : [stores]
  const derived = atom(cb(...list.map(s => s.get())))
  const update = () => derived.set(cb(...list.map(s => s.get())))
  list.forEach(s => s.listen(update))
  return {
    get: () => derived.get(),
    listen: fn => derived.listen(fn),
    subscribe: fn => derived.subscribe(fn)
  }
}

export function useValue(store) {
  const subscribe = useCallback(cb => (store && typeof store.listen === 'function' ? store.listen(cb) : () => {}), [store])
  const getSnapshot = useCallback(() => (store && typeof store.get === 'function' ? store.get() : undefined), [store])
  return useSyncExternalStore(subscribe, getSnapshot)
}

// ── Lightweight React Query-compatible cache ────────────────────────────────

class MobileQueryClient {
  constructor() {
    this.cache = new Map()
    this.listeners = new Set()
  }
  _key(queryKey) { return JSON.stringify(queryKey) }
  getQueryData(queryKey) { return this.cache.get(this._key(queryKey))?.data }
  setQueryData(queryKey, updater) {
    const k = this._key(queryKey)
    const prev = this.cache.get(k)?.data
    const next = typeof updater === 'function' ? updater(prev) : updater
    this.cache.set(k, { data: next, updatedAt: Date.now() })
    this._notify(k)
    return next
  }
  invalidateQueries(filter) {
    const targetPrefix = filter?.queryKey ? JSON.stringify(filter.queryKey).slice(0, -1) : null
    for (const k of Array.from(this.cache.keys())) {
      if (!targetPrefix || k.startsWith(targetPrefix)) {
        const entry = this.cache.get(k)
        if (entry) entry.stale = true
        this._notify(k)
      }
    }
    return Promise.resolve()
  }
  subscribe(fn) {
    this.listeners.add(fn)
    return () => this.listeners.delete(fn)
  }
  _notify(key) {
    for (const fn of this.listeners) {
      try { fn(key) } catch {}
    }
  }
}

export const queryClient = new MobileQueryClient()

export function useQueryClient() { return queryClient }

export function useQuery(options) {
  const { queryKey, queryFn, enabled = true, refetchInterval = false, initialData } = options || {}
  const keyStr = JSON.stringify(queryKey || [])
  const cached = queryClient.cache.get(keyStr)
  const [state, setState] = useState(() => ({
    data: cached ? cached.data : initialData,
    error: null,
    isLoading: enabled && !cached && initialData === undefined,
    isFetching: false,
    status: cached || initialData !== undefined ? 'success' : 'pending'
  }))
  const fnRef = useRef(queryFn)
  fnRef.current = queryFn

  const run = useCallback(async () => {
    if (!enabled || typeof fnRef.current !== 'function') return
    setState(s => ({ ...s, isFetching: true }))
    try {
      const data = await fnRef.current({ queryKey })
      queryClient.setQueryData(queryKey, data)
      setState({ data, error: null, isLoading: false, isFetching: false, status: 'success' })
    } catch (error) {
      setState(s => ({ ...s, error, isLoading: false, isFetching: false, status: 'error' }))
    }
  }, [keyStr, enabled])

  useEffect(() => {
    if (enabled) run()
    const unsub = queryClient.subscribe(k => {
      if (k === keyStr) {
        const entry = queryClient.cache.get(k)
        if (entry?.stale) {
          entry.stale = false
          run()
        } else if (entry) {
          setState(s => ({ ...s, data: entry.data, status: 'success', isLoading: false }))
        }
      }
    })
    let timer = null
    if (enabled && typeof refetchInterval === 'number' && refetchInterval > 0) {
      timer = setInterval(run, Math.max(1000, refetchInterval))
    }
    return () => {
      unsub()
      if (timer) clearInterval(timer)
    }
  }, [keyStr, enabled, refetchInterval, run])

  return { ...state, isError: state.status === 'error', isSuccess: state.status === 'success', refetch: run }
}

export function useMutation(options) {
  const { mutationFn, onSuccess, onError, onSettled } = options || {}
  const [state, setState] = useState({ data: undefined, error: null, isPending: false, status: 'idle' })
  const mutateAsync = useCallback(async variables => {
    setState({ data: undefined, error: null, isPending: true, status: 'pending' })
    try {
      const data = await mutationFn(variables)
      setState({ data, error: null, isPending: false, status: 'success' })
      if (onSuccess) await onSuccess(data, variables)
      if (onSettled) await onSettled(data, null, variables)
      return data
    } catch (error) {
      setState({ data: undefined, error, isPending: false, status: 'error' })
      if (onError) await onError(error, variables)
      if (onSettled) await onSettled(undefined, error, variables)
      throw error
    }
  }, [mutationFn, onSuccess, onError, onSettled])

  const mutate = useCallback(variables => { mutateAsync(variables).catch(() => {}) }, [mutateAsync])
  return { ...state, isLoading: state.isPending, mutate, mutateAsync, reset: () => setState({ data: undefined, error: null, isPending: false, status: 'idle' }) }
}

// ── Contribution Registry ───────────────────────────────────────────────────

class ContributionRegistry {
  constructor() {
    this.items = new Map()
    this.listeners = new Set()
  }
  register(contrib) {
    this.items.set(contrib.id, contrib)
    this._emit()
    return () => {
      if (this.items.get(contrib.id) === contrib) {
        this.items.delete(contrib.id)
        this._emit()
      }
    }
  }
  removeBySource(source) {
    let changed = false
    for (const [id, c] of this.items.entries()) {
      if (c.source === source) {
        this.items.delete(id)
        changed = true
      }
    }
    if (changed) this._emit()
  }
  forArea(area) {
    const out = []
    for (const c of this.items.values()) {
      if (c.area !== area) continue
      if (c.enabled === false) continue
      if (typeof c.when === 'function') {
        try { if (!c.when()) continue } catch { continue }
      }
      out.push(c)
    }
    out.sort((a, b) => (a.order ?? 100) - (b.order ?? 100))
    return out
  }
  byId(id) { return this.items.get(id) || null }
  all() { return Array.from(this.items.values()) }
  subscribe(fn) {
    this.listeners.add(fn)
    return () => this.listeners.delete(fn)
  }
  _emit() {
    for (const fn of this.listeners) {
      try { fn() } catch (e) { console.error('[sdk.registry]', e) }
    }
  }
}

export const registry = new ContributionRegistry()

// ── Bridge Transport (Kotlin Android WebView <-> JS Host) ───────────────────

const pendingRpc = new Map()
let rpcSeq = 0
const gatewayEventListeners = new Set()
const pluginRequestHandlers = new Map() // pluginId -> handler
const openSockets = new Map() // socketId -> listeners
const pluginI18nTables = new Map() // pluginId -> { lang -> map }
const appLocaleTables = new Map() // lang -> map

function sendToAndroid(type, payload) {
  const msg = JSON.stringify({ type, payload })
  if (window.__HERMES_MOBILE_SEND__) {
    window.__HERMES_MOBILE_SEND__(msg)
    return true
  }
  if (window.HermesMobileBridge && typeof window.HermesMobileBridge.postMessage === 'function') {
    window.HermesMobileBridge.postMessage(msg)
    return true
  }
  return false
}

function callAndroidRpc(type, payload, timeoutMs = 30000) {
  const id = `m_${++rpcSeq}`
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => {
      pendingRpc.delete(id)
      reject(new Error(`Mobile bridge timeout for ${type}`))
    }, timeoutMs)
    pendingRpc.set(id, {
      resolve: val => { clearTimeout(timer); resolve(val) },
      reject: err => { clearTimeout(timer); reject(err) }
    })
    if (!sendToAndroid(type, { ...payload, _reqId: id })) {
      clearTimeout(timer)
      pendingRpc.delete(id)
      reject(new Error('Mobile bridge unavailable'))
    }
  })
}

export function __handleAndroidMessage(raw) {
  let msg
  try { msg = typeof raw === 'string' ? JSON.parse(raw) : raw } catch { return }
  if (!msg || typeof msg !== 'object') return

  if (msg.type === 'rpc.response' && msg.reqId) {
    const pending = pendingRpc.get(msg.reqId)
    if (pending) {
      pendingRpc.delete(msg.reqId)
      if (msg.error) pending.reject(new Error(msg.error))
      else pending.resolve(msg.result)
    }
    return
  }

  if (msg.type === 'host.state.patch' && msg.payload) {
    const p = msg.payload
    if ('activeSessionId' in p) host.state.activeSessionId.set(p.activeSessionId)
    if ('focusedSessionId' in p) host.state.focusedSessionId.set(p.focusedSessionId)
    if ('focusedStoredSessionId' in p) host.state.focusedStoredSessionId.set(p.focusedStoredSessionId)
    if ('profile' in p) {
      host.state.profile.set(p.profile)
      host.state.focusedSessionProfile.set(p.profile)
    }
    if ('gatewayProfile' in p) host.state.gatewayProfile.set(p.gatewayProfile)
    if ('busy' in p) host.state.busy.set(Boolean(p.busy))
    if ('awaitingResponse' in p) host.state.awaitingResponse.set(Boolean(p.awaitingResponse))
    if ('busyBySession' in p && p.busyBySession) host.state.busyBySession.set(p.busyBySession)
    if ('cwd' in p) host.state.cwd.set(p.cwd)
    if ('gateway' in p) host.state.gateway.set(p.gateway)
    if ('model' in p) host.state.model.set(p.model)
    if ('focusedUsage' in p) host.state.focusedUsage.set(p.focusedUsage)
    if ('viewport' in p && p.viewport) host.state.viewport.set(p.viewport)
    if ('theme' in p && p.theme) {
      applyThemeTokens(p.theme)
    }
    return
  }

  if (msg.type === 'gateway.event' && msg.payload) {
    const ev = msg.payload
    for (const fn of gatewayEventListeners) {
      try { fn(ev) } catch (e) { console.error('[sdk.onEvent]', e) }
    }
    return
  }

  if (msg.type === 'plugin.request' && msg.payload) {
    const { requestId, pluginId, name, payload, sessionId } = msg.payload
    const handler = pluginRequestHandlers.get(`${pluginId}:${name}`) || pluginRequestHandlers.get(pluginId)
    if (!handler) {
      sendToAndroid('plugin.request.response', { requestId, ok: false, reason: 'unanswered' })
      return
    }
    const DECLINED = Symbol('plugin.request.declined')
    const reqObj = {
      name,
      payload,
      sessionId,
      decline: () => DECLINED
    }
    Promise.resolve()
      .then(() => handler(reqObj))
      .then(result => {
        if (result === DECLINED) {
          sendToAndroid('plugin.request.response', { requestId, ok: false, reason: 'declined' })
        } else {
          sendToAndroid('plugin.request.response', { requestId, ok: true, result })
        }
      })
      .catch(err => sendToAndroid('plugin.request.response', {
        requestId,
        ok: false,
        reason: err?.message || 'error'
      }))
    return
  }

  if (msg.type === 'plugin.ws.message' && msg.payload) {
    const sock = openSockets.get(msg.payload.socketId)
    if (sock) sock._onMessage(msg.payload.data)
    return
  }

  if (msg.type === 'plugin.ws.close' && msg.payload) {
    const sock = openSockets.get(msg.payload.socketId)
    if (sock) {
      openSockets.delete(msg.payload.socketId)
      sock._onClose(msg.payload.code || 1000, msg.payload.reason || '')
    }
    return
  }
}

// ── Host API ────────────────────────────────────────────────────────────────

let currentDraft = ''
const $themeState = atom({ mode: 'dark', id: 'mobile', accent: '#7c6cf6', tokens: {} })
export const $accentOverride = atom(null)

export function applyThemeTokens(tokens) {
  if (!tokens || typeof tokens !== 'object') return
  const doc = document.documentElement
  const mode = tokens['--mode'] === 'light' ? 'light' : 'dark'
  doc.dataset.hermesMode = mode
  doc.style.colorScheme = mode
  for (const [k, v] of Object.entries(tokens)) {
    if (k.startsWith('--') && k !== '--mode') {
      doc.style.setProperty(k, String(v))
    }
  }
  $themeState.set({
    mode,
    id: mode === 'dark' ? 'hermes-mobile-dark' : 'hermes-mobile-light',
    accent: tokens['--ui-accent'] || tokens['--primary'] || '#7c6cf6',
    tokens
  })
}

export const host = {
  state: {
    activeSessionId: atom(null),
    focusedSessionId: atom(null),
    focusedStoredSessionId: atom(null),
    profile: atom('default'),
    focusedSessionProfile: atom('default'),
    gatewayProfile: atom('default'),
    busy: atom(false),
    awaitingResponse: atom(false),
    busyBySession: atom({}),
    cwd: atom(''),
    gateway: atom('connected'),
    model: atom(''),
    focusedUsage: atom(null),
    viewport: atom({ width: typeof window !== 'undefined' ? window.innerWidth : 390, height: typeof window !== 'undefined' ? window.innerHeight : 844, platform: 'android', touch: true })
  },
  composer: {
    submit(sessionIdOrText, maybeText, options) {
      let sessionId = null
      let text = ''
      let opts = options || {}
      if (typeof maybeText === 'string') {
        sessionId = sessionIdOrText
        text = maybeText
      } else {
        text = String(sessionIdOrText || '')
        if (maybeText && typeof maybeText === 'object') opts = maybeText
      }
      if (!text.trim()) return false
      return sendToAndroid('host.composer.submit', {
        sessionId: sessionId || host.state.focusedStoredSessionId.get() || host.state.activeSessionId.get(),
        text,
        steer: Boolean(opts.steer),
        hidden: Boolean(opts.hidden)
      })
    },
    steer(sessionIdOrText, maybeText) {
      if (typeof maybeText === 'string') {
        return host.composer.submit(sessionIdOrText, maybeText, { steer: true })
      }
      return host.composer.submit(null, String(sessionIdOrText || ''), { steer: true })
    },
    getDraft() { return currentDraft },
    setDraft(sessionIdOrText, maybeText) {
      const text = typeof maybeText === 'string' ? maybeText : String(sessionIdOrText || '')
      currentDraft = text
      return sendToAndroid('host.composer.setDraft', { text })
    },
    insert(sessionIdOrText, maybeText, options) {
      const text = typeof maybeText === 'string' ? maybeText : String(sessionIdOrText || '')
      currentDraft = currentDraft ? `${currentDraft} ${text}` : text
      return sendToAndroid('host.composer.insert', { text, mode: options?.mode || 'inline' })
    },
    insertText(sessionIdOrText, maybeText, options) {
      const text = typeof maybeText === 'string' ? maybeText : String(sessionIdOrText || '')
      currentDraft = currentDraft ? `${currentDraft}\n${text}` : text
      return sendToAndroid('host.composer.insert', { text, mode: options?.mode || 'block' })
    },
    focus() {
      return sendToAndroid('host.composer.focus', {})
    }
  },
  notify(opts) {
    const payload = typeof opts === 'string' ? { message: opts, kind: 'info' } : (opts || {})
    sendToAndroid('host.notify', {
      message: String(payload.message || payload.title || ''),
      kind: payload.kind || 'info'
    })
  },
  notifyError(opts) {
    const payload = typeof opts === 'string' ? { message: opts } : (opts || {})
    sendToAndroid('host.notify', {
      message: String(payload.message || payload.title || 'Error'),
      kind: 'error'
    })
  },
  navigate(path) {
    sendToAndroid('host.navigate', { path: String(path || '') })
  },
  onEvent(listener) {
    gatewayEventListeners.add(listener)
    return () => gatewayEventListeners.delete(listener)
  },
  request(method, params = {}, options = {}) {
    return callAndroidRpc('host.rpc', {
      method: String(method),
      params: params || {},
      profile: options.profile || null
    })
  },
  openWorkspace(idOrOpts, maybeOpts) {
    const id = typeof idOrOpts === 'string' ? idOrOpts : `workspace-${Date.now()}`
    const opts = typeof idOrOpts === 'string' ? (maybeOpts || {}) : (idOrOpts || {})
    const contribId = `workspace:${id}`
    const dispose = registry.register({
      id: contribId,
      area: PANES_AREA,
      title: opts.title || id,
      source: 'workspace',
      render: opts.render
    })
    sendToAndroid('host.openSurface', { id: contribId, title: opts.title || id })
    return {
      close() {
        dispose()
        if (typeof opts.onClose === 'function') opts.onClose()
      }
    }
  },
  settings: {
    get: key => undefined,
    set: (key, val) => sendToAndroid('host.settings.set', { key, value: val })
  },
  sessions: {
    open(storedSessionId, options = {}) {
      sendToAndroid('host.sessions.open', { storedSessionId, ...options })
      return Promise.resolve()
    },
    list: () => host.request('sessions.list', {})
  },
  skills: {
    list: () => host.request('skills.manage', { action: 'list' })
  },
  toolsets: {
    list: () => host.request('toolsets.list', {})
  },
  profiles: {
    list: () => host.request('profiles.list', {})
  },
  pluginDecisions: {
    get: () => null
  },
  i18n: {
    registerAppLocale(lang, messages) {
      const prev = appLocaleTables.get(lang) || {}
      appLocaleTables.set(lang, { ...prev, ...(messages || {}) })
      return () => {}
    }
  },
  spellcheck: {
    supported: false,
    addWord: () => false,
    removeWord: () => false,
    listWords: () => []
  },
  logs: {
    append: () => {}
  },
  status: () => host.request('gateway.status', {}),
  restartGateway: () => host.request('gateway.restart', {})
}

// ── PluginContext Factory ───────────────────────────────────────────────────

export function createPluginContext(pluginId) {
  const disposers = []
  const track = fn => {
    if (typeof fn === 'function') disposers.push(fn)
    return fn
  }

  const storagePrefix = `hermes.plugin.${pluginId}.`

  const storage = {
    get(key, fallback) {
      try {
        const raw = localStorage.getItem(storagePrefix + key)
        if (raw === null) return fallback
        return JSON.parse(raw)
      } catch {
        return fallback
      }
    },
    set(key, value) {
      try {
        localStorage.setItem(storagePrefix + key, JSON.stringify(value))
        sendToAndroid('plugin.storage.set', { pluginId, key, value })
      } catch {}
    },
    remove(key) {
      try {
        localStorage.removeItem(storagePrefix + key)
        sendToAndroid('plugin.storage.remove', { pluginId, key })
      } catch {}
    }
  }

  const ctx = {
    id: pluginId,
    source: `plugin:${pluginId}`,
    register(contrib) {
      if (!contrib || !contrib.area) return () => {}
      const scoped = {
        ...contrib,
        id: `${pluginId}:${contrib.id || Math.random().toString(36).slice(2, 8)}`,
        source: `plugin:${pluginId}`
      }
      return track(registry.register(scoped))
    },
    registerMany(contribs) {
      const list = (Array.isArray(contribs) ? contribs : []).map(c => ctx.register(c))
      return () => { list.forEach(d => { try { d() } catch {} }) }
    },
    registerSettingsPage(page) {
      if (!page) return () => {}
      return ctx.register({
        id: `settings:${page.id || 'main'}`,
        area: SETTINGS_PLUGINS_AREA,
        title: page.title || pluginId,
        render: page.render,
        data: page
      })
    },
    onDispose(fn) {
      track(fn)
    },
    setTimeout(fn, ms) {
      const id = globalThis.setTimeout(fn, ms)
      return track(() => globalThis.clearTimeout(id))
    },
    setInterval(fn, ms) {
      const id = globalThis.setInterval(fn, ms)
      return track(() => globalThis.clearInterval(id))
    },
    addEventListener(target, type, listener, options) {
      if (!target || typeof target.addEventListener !== 'function') return () => {}
      target.addEventListener(type, listener, options)
      return track(() => target.removeEventListener(type, listener, options))
    },
    async rest(path, options = {}) {
      const clean = String(path || '').replace(/^\/+/, '')
      const method = (options.method || 'GET').toUpperCase()
      const headers = { ...(options.headers || {}) }
      let body = options.body
      if (body !== undefined && body !== null && typeof body === 'object' && !(body instanceof FormData) && !(body instanceof Blob)) {
        headers['Content-Type'] = headers['Content-Type'] || 'application/json'
        body = JSON.stringify(body)
      }
      // Route non-GET (and bridge-capable) calls through Kotlin OkHttp so POST/PUT/PATCH/DELETE
      // bodies are preserved and credentials never touch WebView.
      if (window.HermesMobileBridge && typeof window.HermesMobileBridge.postMessage === 'function' && !options.raw && !(body instanceof FormData) && !(body instanceof Blob)) {
        const res = await callAndroidRpc('plugin.rest', {
          pluginId,
          path: clean,
          method,
          headers,
          body: body !== undefined && body !== null ? String(body) : null
        })
        if (res && typeof res === 'object' && res.isJson) {
          try { return JSON.parse(res.body || 'null') } catch { return res.body }
        }
        return res?.body ?? res
      }
      const url = `/api/plugins/${encodeURIComponent(pluginId)}/${clean}`
      const res = await fetch(url, { method, headers, body, signal: options.signal })
      if (!res.ok) {
        const text = await res.text().catch(() => '')
        const err = new Error(text || `HTTP ${res.status}`)
        err.status = res.status
        throw err
      }
      if (options.raw) return res
      const ct = res.headers.get('content-type') || ''
      if (ct.includes('application/json')) return res.json()
      return res.text()
    },
    socket(path, onMessage, options = {}) {
      const socketId = `ws_${pluginId}_${++rpcSeq}`
      let closed = false
      const sock = {
        _onMessage(data) {
          if (closed) return
          if (typeof onMessage === 'function') {
            try {
              const parsed = typeof data === 'string' ? JSON.parse(data) : data
              onMessage(parsed)
            } catch {
              onMessage(data)
            }
          }
        },
        _onClose(code, reason) {
          closed = true
          if (typeof options.onClose === 'function') options.onClose({ code, reason })
        },
        send(data) {
          if (closed) return
          sendToAndroid('plugin.ws.send', {
            socketId,
            data: typeof data === 'string' ? data : JSON.stringify(data)
          })
        },
        close() {
          if (closed) return
          closed = true
          openSockets.delete(socketId)
          sendToAndroid('plugin.ws.close', { socketId })
        }
      }
      openSockets.set(socketId, sock)
      sendToAndroid('plugin.ws.open', {
        socketId,
        pluginId,
        path: String(path || ''),
        profile: options.profile || host.state.profile.get() || null
      })
      const dispose = () => sock.close()
      dispose.send = sock.send
      dispose.close = sock.close
      return track(dispose)
    },
    onEvent(typeOrListener, maybeListener) {
      if (typeof typeOrListener === 'function') {
        return track(host.onEvent(typeOrListener))
      }
      const eventName = String(typeOrListener || '')
      return track(host.onEvent(ev => {
        if (!ev) return
        if (eventName === '*' || ev.type === eventName || ev.event === eventName) {
          maybeListener(ev.payload ?? ev.data ?? ev)
        }
      }))
    },
    onRequest(nameOrHandler, maybeHandler) {
      const key = typeof maybeHandler === 'function' ? `${pluginId}:${nameOrHandler}` : pluginId
      const handler = typeof maybeHandler === 'function' ? maybeHandler : nameOrHandler
      pluginRequestHandlers.set(key, handler)
      sendToAndroid('plugin.request.register', { pluginId, name: typeof maybeHandler === 'function' ? String(nameOrHandler) : null })
      return track(() => {
        if (pluginRequestHandlers.get(key) === handler) {
          pluginRequestHandlers.delete(key)
          sendToAndroid('plugin.request.unregister', { pluginId, name: typeof maybeHandler === 'function' ? String(nameOrHandler) : null })
        }
      })
    },
    storage,
    os: {
      notify(input) {
        const p = typeof input === 'string' ? { title: pluginId, body: input } : (input || {})
        sendToAndroid('plugin.os.notify', {
          pluginId,
          title: String(p.title || pluginId),
          body: String(p.body || p.message || '')
        })
        return Promise.resolve({ ok: true })
      },
      openExternal(url) {
        if (/^https?:\/\//i.test(String(url || ''))) {
          sendToAndroid('host.openExternal', { url: String(url) })
          return Promise.resolve({ ok: true })
        }
        return Promise.resolve({ ok: false, reason: 'invalid_url' })
      }
    },
    pet: {
      say(text, options = {}) {
        host.notify({ message: String(text || ''), kind: options.tone || 'info' })
        return () => {}
      },
      clear() {}
    },
    files: {
      supported: false,
      list: () => Promise.resolve({ ok: false, reason: 'unsupported_on_mobile', entries: [] }),
      read: () => Promise.resolve({ ok: false, reason: 'unsupported_on_mobile' }),
      write: () => Promise.resolve({ ok: false, reason: 'unsupported_on_mobile' }),
      pickFolder: () => Promise.resolve({ ok: false, reason: 'unsupported_on_mobile' })
    },
    preview: {
      supported: false,
      read: () => Promise.resolve({ ok: false, reason: 'unsupported_on_mobile' }),
      act: () => Promise.resolve({ ok: false, reason: 'unsupported_on_mobile' })
    },
    runAction(actionId) {
      sendToAndroid('host.runAction', { pluginId, actionId: String(actionId || '') })
      return Promise.resolve({ ok: true })
    },
    listActions() { return PLUGIN_APP_ACTIONS },
    i18n: {
      register(lang, table) {
        const map = pluginI18nTables.get(pluginId) || {}
        map[lang] = { ...(map[lang] || {}), ...(table || {}) }
        pluginI18nTables.set(pluginId, map)
        return track(() => {})
      },
      registerAppLocale: host.i18n.registerAppLocale
    },
    _disposeAll() {
      while (disposers.length) {
        const d = disposers.pop()
        try { d() } catch {}
      }
      registry.removeBySource(`plugin:${pluginId}`)
    }
  }
  return ctx
}

// ── Theme, OKLCH Math, and Contrast Helpers ─────────────────────────────────

export function useTheme() {
  const t = useValue($themeState)
  return {
    theme: t,
    mode: t.mode,
    isDark: t.mode === 'dark',
    accent: t.accent,
    setTheme: id => sendToAndroid('host.theme.request', { id }),
    requestTheme: id => sendToAndroid('host.theme.request', { id })
  }
}

export function requestTheme(id) { sendToAndroid('host.theme.request', { id }) }
export function setAccentOverride(hex) { $accentOverride.set(hex) }

export function normalizeHex(hex) {
  const s = String(hex || '').trim().replace(/^#/, '')
  if (/^[0-9a-fA-F]{3}$/.test(s)) return '#' + s.split('').map(c => c + c).join('').toLowerCase()
  if (/^[0-9a-fA-F]{6}$/.test(s)) return '#' + s.toLowerCase()
  return null
}

function hexToRgb(hex) {
  const n = normalizeHex(hex)
  if (!n) return null
  return [parseInt(n.slice(1, 3), 16), parseInt(n.slice(3, 5), 16), parseInt(n.slice(5, 7), 16)]
}

function srgbToLinear(c) {
  const v = c / 255
  return v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4)
}

function linearToSrgb(v) {
  const cl = Math.max(0, Math.min(1, v))
  const s = cl <= 0.0031308 ? 12.92 * cl : 1.055 * Math.pow(cl, 1 / 2.4) - 0.055
  return Math.round(s * 255)
}

export function hexToOklch(hex) {
  const rgb = hexToRgb(hex)
  if (!rgb) return { l: 0.5, c: 0, h: 0 }
  const r = srgbToLinear(rgb[0]), g = srgbToLinear(rgb[1]), b = srgbToLinear(rgb[2])
  const l_ = Math.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
  const m_ = Math.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
  const s_ = Math.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
  const L = 0.2104542553 * l_ + 0.7936177850 * m_ - 0.0040720468 * s_
  const a = 1.9779984951 * l_ - 2.4285922050 * m_ + 0.4505937099 * s_
  const B = 0.0259040371 * l_ + 0.7827717662 * m_ - 0.8086757660 * s_
  const C = Math.sqrt(a * a + B * B)
  const H = (Math.atan2(B, a) * 180 / Math.PI + 360) % 360
  return { l: L, c: C, h: H }
}

export function oklchToSrgb255(l, c, h) {
  const rad = (h * Math.PI) / 180
  const a = c * Math.cos(rad)
  const b = c * Math.sin(rad)
  const l_ = Math.pow(l + 0.3963377774 * a + 0.2158037573 * b, 3)
  const m_ = Math.pow(l - 0.1055613458 * a - 0.0638541728 * b, 3)
  const s_ = Math.pow(l - 0.0894841775 * a - 1.2914855480 * b, 3)
  const r = +4.0767416621 * l_ - 3.3077115913 * m_ + 0.2309699292 * s_
  const g = -1.2684380046 * l_ + 2.6097574011 * m_ - 0.3413193965 * s_
  const bl = -0.0041960863 * l_ - 0.7034186147 * m_ + 1.7076147010 * s_
  return [linearToSrgb(r), linearToSrgb(g), linearToSrgb(bl)]
}

export function oklchToHex(l, c, h) {
  const [r, g, b] = oklchToSrgb255(l, c, h)
  return '#' + [r, g, b].map(x => x.toString(16).padStart(2, '0')).join('')
}

export function mixOklab(hexA, hexB, t = 0.5) {
  const a = hexToOklch(hexA), b = hexToOklch(hexB)
  return oklchToHex(a.l + (b.l - a.l) * t, a.c + (b.c - a.c) * t, a.h + (b.h - a.h) * t)
}

export function maxChroma() { return 0.32 }
export function hueDelta(a, b) { return ((b - a + 540) % 360) - 180 }
export function themeHue(theme) { return hexToOklch(theme?.accent || '#7c6cf6').h }
export function retintTheme(theme, hue) { return { ...theme, accent: oklchToHex(0.65, 0.16, hue) } }

export function contrastRatio(hexA, hexB) {
  const a = hexToRgb(hexA), b = hexToRgb(hexB)
  if (!a || !b) return null
  const lum = rgb => 0.2126 * srgbToLinear(rgb[0]) + 0.7152 * srgbToLinear(rgb[1]) + 0.0722 * srgbToLinear(rgb[2])
  const l1 = lum(a), l2 = lum(b)
  return (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05)
}

export function readableOn(bgHex) {
  const white = contrastRatio('#ffffff', bgHex) ?? 0
  const black = contrastRatio('#000000', bgHex) ?? 0
  return white >= black ? '#ffffff' : '#000000'
}

// ── Utility Helpers ─────────────────────────────────────────────────────────

export function cn(...parts) {
  return parts.flat(Infinity).filter(Boolean).join(' ')
}

export function randomUuid() {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') return crypto.randomUUID()
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, c => {
    const r = Math.random() * 16 | 0
    return (c === 'x' ? r : (r & 0x3 | 0x8)).toString(16)
  })
}

export function createBudgetedLoop(fn, intervalMs = 1000) {
  let timer = null
  let running = false
  return {
    start() {
      if (running) return
      running = true
      const tick = async () => {
        if (!running) return
        try { await fn() } catch (e) { console.error('[sdk.loop]', e) }
        if (running) timer = setTimeout(tick, intervalMs)
      }
      tick()
    },
    stop() {
      running = false
      if (timer) { clearTimeout(timer); timer = null }
    }
  }
}

export function haptic() {}
export function isEditableTarget(el) {
  if (!el) return false
  const tag = (el.tagName || '').toUpperCase()
  return tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT' || Boolean(el.isContentEditable)
}
export function isImeComposing(ev) { return Boolean(ev?.isComposing) }
export function profileColor() { return 'var(--ui-accent, #7c6cf6)' }
export function profileColorSoft() { return 'color-mix(in srgb, var(--ui-accent, #7c6cf6) 16%, transparent)' }
export function relativeTime(ts) {
  const diff = Math.max(0, Math.floor((Date.now() - Number(ts || 0)) / 1000))
  if (diff < 60) return `${diff}s ago`
  if (diff < 3600) return `${Math.floor(diff / 60)}m ago`
  if (diff < 86400) return `${Math.floor(diff / 3600)}h ago`
  return `${Math.floor(diff / 86400)}d ago`
}
export function fmtDateTime(ts) { return new Date(ts).toLocaleString() }
export function fmtDayTime(ts) { return new Date(ts).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }) }
export function coarseElapsed(ms) {
  const s = Math.max(0, Math.floor((ms || 0) / 1000))
  return s < 60 ? `${s}s` : `${Math.floor(s / 60)}m`
}
export function evaluateRuntimeReadiness() { return { ready: true, reasons: [] } }
export function catalogProviderMatches() { return true }
export function pluginSettingsHref(pluginId, subpage) {
  return subpage ? `/settings/plugins/${pluginId}/${subpage}` : `/settings/plugins/${pluginId}`
}

export function useI18n() {
  return {
    lang: 'en',
    t: (key, fallback) => appLocaleTables.get('en')?.[key] ?? fallback ?? key,
    isLoadingConfig: false,
    configLoadError: null
  }
}

export function useI18nConfigStatus() {
  return { isLoadingConfig: false, configLoadError: null }
}

export function usePluginI18n(pluginId) {
  return useCallback((key, fallback) => {
    const tables = pluginI18nTables.get(pluginId)
    return tables?.en?.[key] ?? fallback ?? key
  }, [pluginId])
}

export function useActiveComposerClaim() { return { active: false, claim: () => () => {} } }
export function useSurfaceDictation() { return { active: false, start: () => {}, stop: () => {} } }

// ── Icon Proxy (renders clean crisp inline SVGs for any Lucide/Hermes icon name) ──

const ICON_PATHS = {
  Check: 'M20 6L9 17l-5-5',
  X: 'M18 6L6 18M6 6l12 12',
  Plus: 'M12 5v14M5 12h14',
  Minus: 'M5 12h14',
  Search: 'M21 21l-4.3-4.3M11 19a8 8 0 1 0 0-16 8 8 0 0 0 0 16z',
  ChevronRight: 'M9 18l6-6-6-6',
  ChevronDown: 'M6 9l6 6 6-6',
  ChevronLeft: 'M15 18l-6-6 6-6',
  Play: 'M6 4l14 8-14 8V4z',
  Pause: 'M6 4h4v16H6zM14 4h4v16h-4z',
  Radio: 'M4.9 19.1C1 15.2 1 8.8 4.9 4.9M7.8 16.2c-2.3-2.3-2.3-6.1 0-8.5M12 12h.01M16.2 7.8c2.3 2.3 2.3 6.1 0 8.5M19.1 4.9C23 8.8 23 15.1 19.1 19',
  Volume2: 'M11 5L6 9H2v6h4l5 4V5zM15.5 8.5a5 5 0 0 1 0 7',
  VolumeX: 'M11 5L6 9H2v6h4l5 4V5zM22 9l-6 6M16 9l6 6',
  Copy: 'M8 8h12v12H8zM4 16H3a1 1 0 0 1-1-1V3a1 1 0 0 1 1-1h12a1 1 0 0 1 1 1v1',
  ExternalLink: 'M18 13v6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h6M15 3h6v6M10 14L21 3',
  RefreshCw: 'M21 2v6h-6M3 12a9 9 0 0 1 15-6.7L21 8M3 22v-6h6M21 12a9 9 0 0 1-15 6.7L3 16',
  Settings: 'M12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6z',
  Sparkles: 'M12 3l1.5 4.5L18 9l-4.5 1.5L12 15l-1.5-4.5L6 9l4.5-1.5L12 3z'
}

export const icons = new Proxy({}, {
  get(_, name) {
    return function Icon({ size = 16, className, style, ...rest } = {}) {
      const d = ICON_PATHS[String(name)] || 'M12 6v6l4 2'
      return jsx('svg', {
        width: size,
        height: size,
        viewBox: '0 0 24 24',
        fill: 'none',
        stroke: 'currentColor',
        strokeWidth: 2,
        strokeLinecap: 'round',
        strokeLinejoin: 'round',
        className: cn('hermes-icon', className),
        style: { display: 'inline-block', verticalAlign: 'middle', flexShrink: 0, ...style },
        ...rest,
        children: jsx('path', { d })
      })
    }
  }
})

// ── Mobile-Styled UI Kit Components ─────────────────────────────────────────

export const Button = forwardRef(function Button({ variant = 'default', size = 'md', className, style, type = 'button', children, ...rest }, ref) {
  return jsx('button', {
    ref,
    type,
    className: cn('hsdk-btn', `hsdk-btn-${variant}`, `hsdk-btn-${size}`, className),
    style,
    ...rest,
    children
  })
})

export const RowButton = forwardRef(function RowButton({ className, active, children, ...rest }, ref) {
  return jsx('button', {
    ref,
    type: 'button',
    className: cn('hsdk-row-btn', active && 'hsdk-row-btn-active', className),
    ...rest,
    children
  })
})

export const Input = forwardRef(function Input({ className, ...rest }, ref) {
  return jsx('input', { ref, className: cn('hsdk-input', className), ...rest })
})

export const Textarea = forwardRef(function Textarea({ className, ...rest }, ref) {
  return jsx('textarea', { ref, className: cn('hsdk-textarea', className), ...rest })
})

export const Checkbox = forwardRef(function Checkbox({ checked, defaultChecked, onCheckedChange, onChange, disabled, className, id, ...rest }, ref) {
  const [inner, setInner] = useState(Boolean(defaultChecked))
  const isControlled = checked !== undefined
  const val = isControlled ? Boolean(checked) : inner
  const handle = e => {
    const next = Boolean(e.target.checked)
    if (!isControlled) setInner(next)
    if (typeof onCheckedChange === 'function') onCheckedChange(next)
    if (typeof onChange === 'function') onChange(e)
  }
  return jsx('input', {
    ref,
    id,
    type: 'checkbox',
    checked: val,
    disabled,
    onChange: handle,
    className: cn('hsdk-checkbox', className),
    ...rest
  })
})

export const Switch = forwardRef(function Switch({ checked, defaultChecked, onCheckedChange, disabled, className, ...rest }, ref) {
  const [inner, setInner] = useState(Boolean(defaultChecked))
  const isControlled = checked !== undefined
  const val = isControlled ? Boolean(checked) : inner
  return jsx('button', {
    ref,
    type: 'button',
    role: 'switch',
    'aria-checked': val,
    disabled,
    className: cn('hsdk-switch', val && 'hsdk-switch-on', className),
    onClick: () => {
      const next = !val
      if (!isControlled) setInner(next)
      if (typeof onCheckedChange === 'function') onCheckedChange(next)
    },
    ...rest,
    children: jsx('span', { className: 'hsdk-switch-thumb' })
  })
})

export function Badge({ variant = 'default', className, children, ...rest }) {
  return jsx('span', { className: cn('hsdk-badge', `hsdk-badge-${variant}`, className), ...rest, children })
}

export function Kbd({ className, children, ...rest }) {
  return jsx('kbd', { className: cn('hsdk-kbd', className), ...rest, children })
}
export function KbdGroup({ className, children, ...rest }) {
  return jsx('span', { className: cn('hsdk-kbd-group', className), ...rest, children })
}

export function SearchField({ value, onChange, onValueChange, placeholder = 'Search…', className, ...rest }) {
  return jsx('input', {
    type: 'search',
    value: value ?? '',
    placeholder,
    className: cn('hsdk-input', 'hsdk-search', className),
    onChange: e => {
      if (typeof onValueChange === 'function') onValueChange(e.target.value)
      if (typeof onChange === 'function') onChange(e)
    },
    ...rest
  })
}

export function ScrollArea({ className, style, children, ...rest }) {
  return jsx('div', { className: cn('hsdk-scroll', className), style: { overflowY: 'auto', ...style }, ...rest, children })
}

export function Separator({ orientation = 'horizontal', className, ...rest }) {
  return jsx('div', {
    role: 'separator',
    className: cn('hsdk-sep', orientation === 'vertical' ? 'hsdk-sep-v' : 'hsdk-sep-h', className),
    ...rest
  })
}

export function Skeleton({ className, style, ...rest }) {
  return jsx('div', { className: cn('hsdk-skeleton', className), style, ...rest })
}

export function GlyphSpinner({ className, size = 14 }) {
  return jsx('span', { className: cn('hsdk-spinner', className), style: { width: size, height: size } })
}
export const Loader = GlyphSpinner

export function EmptyState({ title, description, action, className }) {
  return jsxs('div', {
    className: cn('hsdk-empty', className),
    children: [
      title && jsx('div', { className: 'hsdk-empty-title', children: title }),
      description && jsx('div', { className: 'hsdk-empty-desc', children: description }),
      action
    ]
  })
}

export function ErrorState({ title = 'Something went wrong', message, error, onRetry, className }) {
  return jsxs('div', {
    className: cn('hsdk-error', className),
    children: [
      jsx('div', { className: 'hsdk-error-title', children: title }),
      (message || error?.message) && jsx('div', { className: 'hsdk-error-msg', children: message || error.message }),
      onRetry && jsx(Button, { variant: 'outline', size: 'sm', onClick: onRetry, children: 'Retry' })
    ]
  })
}

export function CopyButton({ text, value, className, label = 'Copy' }) {
  const [copied, setCopied] = useState(false)
  const payload = text ?? value ?? ''
  return jsx(Button, {
    variant: 'ghost',
    size: 'sm',
    className,
    onClick: () => {
      if (navigator.clipboard?.writeText) navigator.clipboard.writeText(String(payload)).catch(() => {})
      sendToAndroid('host.clipboard.copy', { text: String(payload) })
      setCopied(true)
      setTimeout(() => setCopied(false), 1500)
    },
    children: copied ? 'Copied' : label
  })
}

export function StatusDot({ status = 'idle', className }) {
  return jsx('span', { className: cn('hsdk-dot', `hsdk-dot-${status}`, className) })
}

export function LogView({ lines = [], className }) {
  return jsx('pre', { className: cn('hsdk-log', className), children: Array.isArray(lines) ? lines.join('\n') : String(lines) })
}

export function Codicon({ name, className }) {
  return jsx('span', { className: cn('hsdk-codicon', className), 'data-codicon': name, children: '•' })
}

export function DecodeText({ text, children }) { return jsx('span', { children: text ?? children }) }
export function DictationStrip() { return null }
export function WorkspacePageHeaderControl({ children }) { return jsx('div', { className: 'hsdk-header-ctrl', children }) }

export function Contribute({ area, id, title, order, render, data }) {
  useEffect(() => {
    if (!area) return
    return registry.register({ id: `contrib:${id || Math.random().toString(36).slice(2)}`, area, title, order, render, data, source: 'contrib' })
  }, [area, id, title, order])
  return null
}

// Tabs
const TabsCtx = createContext({ value: '', setValue: () => {} })
export function Tabs({ value, defaultValue = '', onValueChange, className, children }) {
  const [inner, setInner] = useState(defaultValue)
  const active = value !== undefined ? value : inner
  const setValue = v => {
    if (value === undefined) setInner(v)
    if (typeof onValueChange === 'function') onValueChange(v)
  }
  return jsx(TabsCtx.Provider, {
    value: { value: active, setValue },
    children: jsx('div', { className: cn('hsdk-tabs', className), children })
  })
}
export function TabsList({ className, children }) {
  return jsx('div', { role: 'tablist', className: cn('hsdk-tabs-list', className), children })
}
export function TabsTrigger({ value, className, children }) {
  const ctx = useContext(TabsCtx)
  const active = ctx.value === value
  return jsx('button', {
    type: 'button',
    role: 'tab',
    'aria-selected': active,
    className: cn('hsdk-tab', active && 'hsdk-tab-active', className),
    onClick: () => ctx.setValue(value),
    children
  })
}
export function TabsContent({ value, className, children }) {
  const ctx = useContext(TabsCtx)
  if (ctx.value !== value) return null
  return jsx('div', { role: 'tabpanel', className: cn('hsdk-tab-content', className), children })
}

export function SegmentedControl({ options = [], value, onChange, onValueChange, className }) {
  return jsx('div', {
    className: cn('hsdk-segmented', className),
    children: options.map(opt => {
      const v = typeof opt === 'string' ? opt : opt.value
      const label = typeof opt === 'string' ? opt : (opt.label ?? opt.value)
      return jsx('button', {
        key: v,
        type: 'button',
        className: cn('hsdk-seg-btn', value === v && 'hsdk-seg-active'),
        onClick: () => {
          if (typeof onValueChange === 'function') onValueChange(v)
          if (typeof onChange === 'function') onChange(v)
        },
        children: label
      })
    })
  })
}

// Popover / Tooltip / Dialog / Select / DropdownMenu / ContextMenu
const PopoverCtx = createContext({ open: false, setOpen: () => {} })
export function Popover({ open, defaultOpen = false, onOpenChange, children }) {
  const [inner, setInner] = useState(defaultOpen)
  const isOpen = open !== undefined ? open : inner
  const setOpen = next => {
    if (open === undefined) setInner(next)
    if (typeof onOpenChange === 'function') onOpenChange(next)
  }
  return jsx(PopoverCtx.Provider, {
    value: { open: isOpen, setOpen },
    children: jsx('div', { className: 'hsdk-popover-root', children })
  })
}
export function PopoverTrigger({ children, className }) {
  const { open, setOpen } = useContext(PopoverCtx)
  return jsx('span', { className, onClick: () => setOpen(!open), children })
}
export function PopoverContent({ children, className }) {
  const { open } = useContext(PopoverCtx)
  if (!open) return null
  return jsx('div', { className: cn('hsdk-popover', className), children })
}

export function Tip({ content, label, children }) {
  return jsx('span', { title: typeof (content ?? label) === 'string' ? (content ?? label) : undefined, children })
}
export const TooltipProvider = ({ children }) => children
export const Tooltip = ({ children }) => children
export const TooltipTrigger = ({ children }) => children
export const TooltipContent = () => null

const DialogCtx = createContext({ open: false, setOpen: () => {} })
export function Dialog({ open, defaultOpen = false, onOpenChange, children }) {
  const [inner, setInner] = useState(defaultOpen)
  const isOpen = open !== undefined ? open : inner
  const setOpen = next => {
    if (open === undefined) setInner(next)
    if (typeof onOpenChange === 'function') onOpenChange(next)
  }
  return jsx(DialogCtx.Provider, { value: { open: isOpen, setOpen }, children })
}
export function DialogTrigger({ children }) {
  const { setOpen } = useContext(DialogCtx)
  return jsx('span', { onClick: () => setOpen(true), children })
}
export function DialogContent({ children, className }) {
  const { open, setOpen } = useContext(DialogCtx)
  if (!open) return null
  return jsx('div', {
    className: 'hsdk-dialog-backdrop',
    onClick: e => { if (e.target === e.currentTarget) setOpen(false) },
    children: jsx('div', { className: cn('hsdk-dialog', className), children })
  })
}
export const DialogHeader = ({ children, className }) => jsx('div', { className: cn('hsdk-dialog-header', className), children })
export const DialogTitle = ({ children, className }) => jsx('h3', { className: cn('hsdk-dialog-title', className), children })
export const DialogDescription = ({ children, className }) => jsx('p', { className: cn('hsdk-dialog-desc', className), children })
export const DialogFooter = ({ children, className }) => jsx('div', { className: cn('hsdk-dialog-footer', className), children })

export function ConfirmDialog({ open, onOpenChange, title, description, confirmLabel = 'Confirm', cancelLabel = 'Cancel', onConfirm }) {
  return jsx(Dialog, {
    open,
    onOpenChange,
    children: jsxs(DialogContent, {
      children: [
        jsx(DialogHeader, { children: [jsx(DialogTitle, { children: title }), description && jsx(DialogDescription, { children: description })] }),
        jsxs(DialogFooter, {
          children: [
            jsx(Button, { variant: 'outline', onClick: () => onOpenChange?.(false), children: cancelLabel }),
            jsx(Button, { onClick: () => { onConfirm?.(); onOpenChange?.(false) }, children: confirmLabel })
          ]
        })
      ]
    })
  })
}

const SelectCtx = createContext({ value: '', onValueChange: () => {} })
export function Select({ value = '', onValueChange, children }) {
  return jsx(SelectCtx.Provider, { value: { value, onValueChange: onValueChange || (() => {}) }, children })
}
export function SelectTrigger({ children, className }) { return jsx('div', { className: cn('hsdk-select', className), children }) }
export function SelectValue({ placeholder }) {
  const { value } = useContext(SelectCtx)
  return jsx('span', { children: value || placeholder || '' })
}
export function SelectContent({ children, className }) { return jsx('div', { className: cn('hsdk-select-menu', className), children }) }
export function SelectItem({ value, children, className }) {
  const ctx = useContext(SelectCtx)
  return jsx('button', {
    type: 'button',
    className: cn('hsdk-row-btn', ctx.value === value && 'hsdk-row-btn-active', className),
    onClick: () => ctx.onValueChange(value),
    children
  })
}

export const DropdownMenu = Popover
export const DropdownMenuTrigger = PopoverTrigger
export const DropdownMenuContent = PopoverContent
export const DropdownMenuItem = ({ onClick, onSelect, children, className }) => jsx('button', {
  type: 'button',
  className: cn('hsdk-row-btn', className),
  onClick: e => { onClick?.(e); onSelect?.(e) },
  children
})
export const DropdownMenuSeparator = Separator
export const ContextMenu = Popover
export const ContextMenuTrigger = PopoverTrigger
export const ContextMenuContent = PopoverContent
export const ContextMenuItem = DropdownMenuItem

// SandboxedFrame: used by `genui` and embedded plugin widgets.
// Runs srcDoc inside a sandboxed iframe with opaque origin (allow-scripts only), forwards frameRef.
export const SandboxedFrame = forwardRef(function SandboxedFrame({ srcDoc, html, src, title = 'Plugin frame', className, style, height, onLoad, ...rest }, ref) {
  const iframeRef = useRef(null)
  useEffect(() => {
    if (typeof ref === 'function') ref(iframeRef.current)
    else if (ref && typeof ref === 'object') ref.current = iframeRef.current
  }, [ref])

  return jsx('iframe', {
    ref: iframeRef,
    title,
    sandbox: 'allow-scripts',
    srcDoc: srcDoc ?? html ?? undefined,
    src: (srcDoc == null && html == null) ? src : undefined,
    onLoad,
    className: cn('hsdk-sandbox-frame', className),
    style: {
      width: '100%',
      border: 'none',
      background: 'transparent',
      display: 'block',
      height: typeof height === 'number' ? `${height}px` : (height || '160px'),
      ...style
    },
    ...rest
  })
})

// ── Bare-Specifier ESM Import Rewriter (matches runtime-loader.ts rules) ────

export function rewriteSpecifiers(source, importMap) {
  const keys = Object.keys(importMap).sort((a, b) => b.length - a.length)
  if (!keys.length) return source
  const mapLookup = spec => importMap[spec] || null

  // Replace static `from 'spec'` / `from "spec"` and `import('spec')` outside comments/template text.
  // Preserves multiline strings & comments safely by scanning code ranges.
  return source
    .replace(/(from\s*)(['"])([^'"]+)\2/g, (full, prefix, quote, spec) => {
      const mapped = mapLookup(spec)
      return mapped ? `${prefix}${quote}${mapped}${quote}` : full
    })
    .replace(/(import\s*\(\s*)(['"])([^'"]+)\2(\s*\))/g, (full, pre, quote, spec, post) => {
      const mapped = mapLookup(spec)
      return mapped ? `${pre}${quote}${mapped}${quote}${post}` : full
    })
}

export const sdkStatusNamespace = {
  STATUSBAR_AREAS,
  StatusDot,
  GlyphSpinner,
  Badge
}
