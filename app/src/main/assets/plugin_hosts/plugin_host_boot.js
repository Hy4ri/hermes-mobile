// Bootloader for Hermes Mobile @hermes/plugin-sdk WebView host.
// Supports 4 modes: headless (Family B coordinator), surface (ROUTES/PANES/SETTINGS),
// directive (TRANSCRIPT_DIRECTIVE_AREA / claimed plugin.card), and tool-media (TOOL_MEDIA_RENDERER_AREA).

import React, { Component, createRoot, jsx, jsxs, useEffect, useState } from './react_compat.js'
import * as sdk from './hermes_plugin_sdk.js'

const {
  __handleAndroidMessage,
  applyThemeTokens,
  createPluginContext,
  host,
  registry,
  rewriteSpecifiers,
  sdkStatusNamespace,
  COMPOSER_AREAS,
  KANBAN_CARD_AREAS,
  MODEL_MENU_ROW_AREA,
  PALETTE_AREA,
  PANES_AREA,
  ROUTES_AREA,
  SESSION_ROW_AREAS,
  SETTINGS_PLUGINS_AREA,
  SIDEBAR_NAV_AREA,
  STATUSBAR_AREAS,
  THEMES_AREA,
  TOOL_MEDIA_RENDERER_AREA,
  TRANSCRIPT_DIRECTIVE_AREA
} = sdk

// ── Install Live Global Shims for Runtime ESM Plugins ───────────────────────

const jsxRuntimeNs = {
  Fragment: React.Fragment,
  jsx: React.createElement ? (t, p, k) => (k !== undefined ? { ...sdk_jsx(t, p, k) } : sdk_jsx(t, p)) : null
}
function sdk_jsx(type, props, key) {
  return key !== undefined ? jsx(type, props, key) : jsx(type, props)
}

globalThis.__HERMES_PLUGIN_SDK__ = sdk
globalThis.__HERMES_PLUGIN_SDK_STATUS__ = sdkStatusNamespace
globalThis.__HERMES_REACT__ = React
globalThis.__HERMES_REACT_JSX__ = { Fragment: React.Fragment, jsx, jsxs }
globalThis.__HERMES_REACT_JSX_DEV__ = { Fragment: React.Fragment, jsx, jsxs, jsxDEV: jsx }

function buildShimBlobUrl(globalKey) {
  const obj = globalThis[globalKey]
  const names = Object.keys(obj).filter(n => n !== 'default' && /^[A-Za-z_$][\w$]*$/.test(n))
  const code =
    `const m = globalThis.${globalKey};\n` +
    `export default m.default ?? m;\n` +
    (names.length ? `export const { ${names.join(', ')} } = m;\n` : '')
  return URL.createObjectURL(new Blob([code], { type: 'text/javascript' }))
}

let cachedImportMap = null
function getImportMap() {
  if (!cachedImportMap) {
    cachedImportMap = {
      '@hermes/plugin-sdk/status': buildShimBlobUrl('__HERMES_PLUGIN_SDK_STATUS__'),
      '@hermes/plugin-sdk': buildShimBlobUrl('__HERMES_PLUGIN_SDK__'),
      'react/jsx-dev-runtime': buildShimBlobUrl('__HERMES_REACT_JSX_DEV__'),
      'react/jsx-runtime': buildShimBlobUrl('__HERMES_REACT_JSX__'),
      react: buildShimBlobUrl('__HERMES_REACT__')
    }
  }
  return cachedImportMap
}

// ── Bridge Helpers (Android Download & External URL Interception) ───────────

function postBridge(type, payload) {
  const msg = JSON.stringify({ type, payload })
  if (window.__HERMES_MOBILE_SEND__) {
    window.__HERMES_MOBILE_SEND__(msg)
  } else if (window.HermesMobileBridge?.postMessage) {
    window.HermesMobileBridge.postMessage(msg)
  }
}

// Intercept blob: / data: <a download> exports (e.g. hermes-genui PNG/CSV/MD/JSON exports)
const origAnchorClick = HTMLAnchorElement.prototype.click
HTMLAnchorElement.prototype.click = function interceptedClick() {
  const href = this.getAttribute('href') || ''
  const downloadName = this.getAttribute('download')
  if (downloadName && (href.startsWith('blob:') || href.startsWith('data:'))) {
    fetch(href)
      .then(r => r.blob())
      .then(blob => new Promise((resolve, reject) => {
        const reader = new FileReader()
        reader.onloadend = () => resolve({ dataUrl: reader.result, mime: blob.type || 'application/octet-stream' })
        reader.onerror = reject
        reader.readAsDataURL(blob)
      }))
      .then(({ dataUrl, mime }) => {
        const base64 = String(dataUrl || '').split(',')[1] || ''
        postBridge('host.export', { filename: downloadName, mimeType: mime, base64 })
      })
      .catch(err => console.warn('[plugin-host] export capture failed:', err))
    return
  }
  if (/^https?:\/\//i.test(href)) {
    postBridge('host.openExternal', { url: href })
    return
  }
  return origAnchorClick.apply(this, arguments)
}

// Intercept window.open for external https:// links from SandboxedFrame / plugins
window.open = function interceptedOpen(url) {
  if (/^https?:\/\//i.test(String(url || ''))) {
    postBridge('host.openExternal', { url: String(url) })
  }
  return null
}

// ── Loaded Plugin Lifecycle ─────────────────────────────────────────────────

const loadedPlugins = new Map() // id -> { ctx, moduleUrl, error }

export async function loadPluginSource(pluginId, sourceCode) {
  unloadPlugin(pluginId)
  const rewritten = rewriteSpecifiers(sourceCode, getImportMap())
  const moduleUrl = URL.createObjectURL(new Blob([rewritten], { type: 'text/javascript' }))
  const ctx = createPluginContext(pluginId)
  try {
    const mod = await import(moduleUrl)
    const def = mod.default || mod
    if (!def || typeof def.register !== 'function') {
      throw new Error(`Plugin "${pluginId}" does not export default { register(ctx) }`)
    }
    const id = def.id || pluginId
    const maybeCleanup = await def.register(ctx)
    loadedPlugins.set(id, { ctx, moduleUrl, cleanup: typeof maybeCleanup === 'function' ? maybeCleanup : null })
    publishContributionsSnapshot()
    postBridge('plugin.loaded', { id, ok: true })
    return { ok: true, id }
  } catch (err) {
    ctx._disposeAll()
    URL.revokeObjectURL(moduleUrl)
    const msg = err?.message || String(err)
    console.error(`[plugin-host] failed to load ${pluginId}:`, err)
    postBridge('plugin.load.error', { pluginId, error: msg })
    postBridge('plugin.loaded', { id: pluginId, ok: false, error: msg })
    return { ok: false, id: pluginId, error: msg }
  }
}

export function unloadPlugin(pluginId) {
  const existing = loadedPlugins.get(pluginId)
  if (!existing) return
  loadedPlugins.delete(pluginId)
  try { if (existing.cleanup) existing.cleanup() } catch {}
  try { existing.ctx._disposeAll() } catch {}
  try { URL.revokeObjectURL(existing.moduleUrl) } catch {}
  publishContributionsSnapshot()
}

export function unloadAllPlugins() {
  for (const id of Array.from(loadedPlugins.keys())) {
    unloadPlugin(id)
  }
}

// ── Family B Snapshot Publisher ─────────────────────────────────────────────

function publishContributionsSnapshot() {
  const directives = registry.forArea(TRANSCRIPT_DIRECTIVE_AREA)
    .map(c => ({ id: c.id, source: c.source, name: c.data?.name }))
    .filter(d => typeof d.name === 'string' && d.name.length > 0)

  const toolMedia = registry.forArea(TOOL_MEDIA_RENDERER_AREA)
    .map(c => ({ id: c.id, source: c.source, tools: Array.isArray(c.data?.tools) ? c.data.tools : [] }))
    .filter(t => t.tools.length > 0)

  const routes = registry.forArea(ROUTES_AREA).map(c => ({
    id: c.id,
    source: c.source,
    title: c.title || c.data?.title || c.id,
    path: c.data?.path || `/${c.id}`
  }))

  const sidebarNav = registry.forArea(SIDEBAR_NAV_AREA).map(c => ({
    id: c.id,
    source: c.source,
    title: c.title || c.data?.label || c.data?.title || c.id,
    path: c.data?.path || c.data?.to || `/${c.id}`,
    icon: typeof c.data?.icon === 'string' ? c.data.icon : null,
    order: c.order ?? 100
  }))

  const panes = registry.forArea(PANES_AREA).map(c => ({
    id: c.id,
    source: c.source,
    title: c.title || c.id
  }))

  const settingsPages = registry.forArea(SETTINGS_PLUGINS_AREA).map(c => ({
    id: c.id,
    source: c.source,
    title: c.title || c.data?.title || c.id
  }))

  const palette = registry.forArea(PALETTE_AREA).map(c => ({
    id: c.id,
    source: c.source,
    title: c.title || c.data?.label || c.data?.title || c.id,
    subtitle: c.data?.description || c.data?.subtitle || '',
    category: c.data?.category || 'Plugin'
  }))

  const themes = registry.forArea(THEMES_AREA).map(c => ({
    id: c.id,
    source: c.source,
    label: c.title || c.data?.name || c.data?.label || c.id,
    mode: c.data?.mode || (c.data?.dark === false ? 'light' : 'dark'),
    accent: c.data?.colors?.accent || c.data?.accent || null,
    background: c.data?.colors?.background || c.data?.background || null
  }))

  const hasComposerMiddleware = registry.forArea(COMPOSER_AREAS.middleware).length > 0
  const statusBarCount = registry.forArea(STATUSBAR_AREAS.left).length + registry.forArea(STATUSBAR_AREAS.right).length

  postBridge('contrib.snapshot', {
    loadedPlugins: Array.from(loadedPlugins.keys()),
    directives,
    toolMedia,
    routes,
    sidebarNav,
    panes,
    settingsPages,
    palette,
    themes,
    hasComposerMiddleware,
    statusBarCount
  })
}

registry.subscribe(publishContributionsSnapshot)

// ── Error Boundary & Surface Renderers ──────────────────────────────────────

class PluginErrorBoundary extends Component {
  constructor(props) {
    super(props)
    this.state = { error: null }
  }
  static getDerivedStateFromError(error) {
    return { error }
  }
  render() {
    if (this.state.error) {
      return jsxs('div', {
        className: 'hsdk-error',
        children: [
          jsx('div', { className: 'hsdk-error-title', children: 'Plugin render error' }),
          jsx('div', { className: 'hsdk-error-msg', children: this.state.error?.message || String(this.state.error) })
        ]
      })
    }
    return this.props.children
  }
}

function SurfaceMount({ mode, mountParams }) {
  const [, tick] = useState(0)
  useEffect(() => registry.subscribe(() => tick(n => n + 1)), [])

  if (mode === 'headless') return null

  if (mode === 'directive') {
    const { name, attrs = {}, source = '', streaming = false, sessionId = null } = mountParams || {}
    const match = registry.forArea(TRANSCRIPT_DIRECTIVE_AREA).find(c => c.data?.name === name)
    if (!match || typeof match.data?.render !== 'function') {
      return null
    }
    return jsx(PluginErrorBoundary, {
      children: match.data.render({ attrs, source, streaming, sessionId })
    })
  }

  if (mode === 'tool-media') {
    const { toolName, toolCallId, args = {}, result = null, file = {}, sessionId = null } = mountParams || {}
    const match = registry.forArea(TOOL_MEDIA_RENDERER_AREA).find(c => {
      const tools = Array.isArray(c.data?.tools) ? c.data.tools : []
      return tools.some(pat => pat === toolName || (pat.endsWith('*') && toolName.startsWith(pat.slice(0, -1))))
    })
    if (!match || typeof match.data?.render !== 'function') return null
    const fileArg = {
      ...file,
      resolveUrl: () => Promise.resolve(file.url || ''),
      showInFolder: null
    }
    return jsx(PluginErrorBoundary, {
      children: match.data.render({
        file: fileArg,
        toolName,
        toolCallId,
        args,
        result,
        sessionId,
        fallback: null
      })
    })
  }

  if (mode === 'surface') {
    const targetId = mountParams?.id
    const targetPath = mountParams?.path
    let contrib = targetId ? registry.byId(targetId) : null
    if (!contrib && targetPath) {
      contrib = registry.forArea(ROUTES_AREA).find(c => c.data?.path === targetPath) || null
    }
    if (!contrib && mountParams?.area === 'statusbar') {
      const items = [...registry.forArea(STATUSBAR_AREAS.left), ...registry.forArea(STATUSBAR_AREAS.right)]
      return jsx('div', {
        className: 'hsdk-statusbar-strip',
        children: items.map(c => jsx(PluginErrorBoundary, {
          key: c.id,
          children: typeof c.render === 'function' ? c.render() : null
        }))
      })
    }
    if (!contrib) {
      return jsx(sdk.EmptyState, { title: 'Plugin view unavailable', description: 'Enable the plugin to view this page.' })
    }
    const renderer = contrib.render || contrib.data?.render || contrib.data?.component
    if (typeof renderer !== 'function') {
      return jsx(sdk.EmptyState, { title: contrib.title || 'Plugin surface' })
    }
    return jsx(PluginErrorBoundary, { children: renderer() })
  }

  return null
}

// ── Host Controller API (called from Android Kotlin over evaluateJavascript / WebMessage) ──

let activeMode = 'headless'
let activeMountParams = {}
let appRoot = null

function renderCurrent() {
  const el = document.getElementById('hermes-plugin-root')
  if (!el) return
  if (!appRoot) appRoot = createRoot(el)
  appRoot.render(jsx(SurfaceMount, { mode: activeMode, mountParams: activeMountParams }))
}

window.__HERMES_HOST__ = {
  receive(raw) {
    let msg
    try { msg = typeof raw === 'string' ? JSON.parse(raw) : raw } catch { return }
    if (!msg) return
    if (msg.type === 'plugin.load') {
      const pid = msg.payload?.pluginId || msg.payload?.id
      loadPluginSource(pid, msg.payload?.source || '').then(() => renderCurrent())
      return
    }
    if (msg.type === 'plugin.unload') {
      unloadPlugin(msg.payload?.pluginId || msg.payload?.id)
      renderCurrent()
      return
    }
    if (msg.type === 'plugin.unloadAll') {
      unloadAllPlugins()
      renderCurrent()
      return
    }
    if (msg.type === 'host.state.patch' && msg.payload) {
      if (msg.payload.cssTokens || msg.payload.themeMode) {
        applyThemeTokens(msg.payload.cssTokens || {}, msg.payload.themeMode !== 'light')
      }
      __handleAndroidMessage(msg)
      return
    }
    if (msg.type === 'surface.mount') {
      activeMode = msg.payload.mode || 'surface'
      activeMountParams = msg.payload.params || {}
      renderCurrent()
      return
    }
    if (msg.type === 'palette.invoke') {
      const item = registry.byId(msg.payload.id)
      const fn = item?.data?.run || item?.data?.handler || item?.data?.onSelect || item?.data?.action
      if (typeof fn === 'function') {
        try { fn() } catch (e) { console.error('[plugin-host] palette error:', e) }
      }
      return
    }
    if (msg.type === 'composer.middleware') {
      const requestId = msg.payload.requestId || msg.payload.reqId
      let draft = msg.payload.text ?? msg.payload.draft
      const middlewares = registry.forArea(COMPOSER_AREAS.middleware)
      ;(async () => {
        for (const m of middlewares) {
          const handler = m.data?.handler || m.data?.transform
          if (typeof handler === 'function') {
            const res = await handler(draft)
            if (res === null) { draft = null; break }
            if (res !== undefined) draft = res
          }
        }
        postBridge('composer.middleware.result', { requestId, text: draft ?? (msg.payload.text ?? msg.payload.draft) })
      })().catch(() => postBridge('composer.middleware.result', { requestId, text: msg.payload.text ?? msg.payload.draft }))
      return
    }
    if (msg.type === 'badges.eval') {
      const requestId = msg.payload.requestId || msg.payload.reqId
      const { area } = msg.payload
      const context = msg.payload.item ?? msg.payload.context
      const contribs = registry.forArea(area)
      const badges = []
      for (const c of contribs) {
        const fn = c.data?.badge || c.data?.getBadges || c.data?.evaluate
        if (typeof fn === 'function') {
          try {
            const out = fn(context)
            if (Array.isArray(out)) badges.push(...out.filter(Boolean))
            else if (out) badges.push(out)
          } catch {}
        }
      }
      postBridge('badges.eval.result', { requestId, badges })
      return
    }
    __handleAndroidMessage(msg)
  },
  applyTheme: applyThemeTokens,
  loadPluginSource,
  unloadPlugin,
  mount(mode, params) {
    activeMode = mode
    activeMountParams = params || {}
    renderCurrent()
  }
}

// Auto-report height changes for inline directive / tool-media cards
const rootEl = document.getElementById('hermes-plugin-root')
if (rootEl && typeof ResizeObserver !== 'undefined') {
  let lastHeight = 0
  const ro = new ResizeObserver(() => {
    const h = Math.ceil(rootEl.getBoundingClientRect().height)
    if (h !== lastHeight && h > 0) {
      lastHeight = h
      postBridge('surface.resize', { height: h })
    }
  })
  ro.observe(rootEl)
}

postBridge('host.ready', { ok: true })
