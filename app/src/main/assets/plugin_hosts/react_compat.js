// Zero-dependency React 18/19-compatible reconciler & hooks runtime for Hermes Mobile plugin host.
// Pure ES module source (no build artifacts, F-Droid reproducible).

export const Fragment = Symbol.for('react.fragment')
const ELEMENT_TYPE = Symbol.for('react.transitional.element')
const CONTEXT_TYPE = Symbol.for('react.context')
const PROVIDER_TYPE = Symbol.for('react.provider')
const MEMO_TYPE = Symbol.for('react.memo')
const FORWARD_REF_TYPE = Symbol.for('react.forward_ref')
const PORTAL_TYPE = Symbol.for('react.portal')
const SVG_NS = 'http://www.w3.org/2000/svg'

const UNITLESS_PROPS = new Set([
  'animationIterationCount', 'aspectRatio', 'borderImageOutset', 'borderImageSlice',
  'borderImageWidth', 'boxFlex', 'boxFlexGroup', 'boxOrdinalGroup', 'columnCount',
  'columns', 'flex', 'flexGrow', 'flexPositive', 'flexShrink', 'flexNegative',
  'flexOrder', 'gridArea', 'gridRow', 'gridRowEnd', 'gridRowSpan', 'gridRowStart',
  'gridColumn', 'gridColumnEnd', 'gridColumnSpan', 'gridColumnStart', 'fontWeight',
  'lineClamp', 'lineHeight', 'opacity', 'order', 'orphans', 'scale', 'tabSize',
  'widows', 'zIndex', 'zoom', 'fillOpacity', 'floodOpacity', 'stopOpacity',
  'strokeDasharray', 'strokeDashoffset', 'strokeMiterlimit', 'strokeOpacity', 'strokeWidth'
])

let idCounter = 0

export function isValidElement(obj) {
  return Boolean(obj && typeof obj === 'object' && obj.$$typeof === ELEMENT_TYPE)
}

export function createElement(type, config, ...children) {
  const props = {}
  let key = null
  let ref = null
  if (config != null) {
    for (const k in config) {
      if (k === 'key') {
        if (config.key !== undefined) key = String(config.key)
      } else if (k === 'ref') {
        if (config.ref !== undefined) ref = config.ref
      } else if (k !== '__self' && k !== '__source') {
        props[k] = config[k]
      }
    }
  }
  if (children.length === 1) {
    props.children = children[0]
  } else if (children.length > 1) {
    props.children = children
  }
  return { $$typeof: ELEMENT_TYPE, type, key, ref, props }
}

export function jsx(type, config, maybeKey) {
  const props = {}
  let key = maybeKey !== undefined ? String(maybeKey) : null
  let ref = null
  if (config != null) {
    for (const k in config) {
      if (k === 'key') {
        if (config.key !== undefined) key = String(config.key)
      } else if (k === 'ref') {
        if (config.ref !== undefined) ref = config.ref
      } else if (k !== '__self' && k !== '__source') {
        props[k] = config[k]
      }
    }
  }
  return { $$typeof: ELEMENT_TYPE, type, key, ref, props }
}

export const jsxs = jsx
export const jsxDEV = jsx

export function cloneElement(element, config, ...children) {
  if (!isValidElement(element)) return element
  const nextProps = { ...element.props }
  let key = element.key
  let ref = element.ref
  if (config != null) {
    for (const k in config) {
      if (k === 'key' && config.key !== undefined) key = String(config.key)
      else if (k === 'ref' && config.ref !== undefined) ref = config.ref
      else nextProps[k] = config[k]
    }
  }
  if (children.length === 1) nextProps.children = children[0]
  else if (children.length > 1) nextProps.children = children
  return { $$typeof: ELEMENT_TYPE, type: element.type, key, ref, props: nextProps }
}

export const Children = {
  toArray(children) {
    const out = []
    const walk = item => {
      if (item == null || typeof item === 'boolean') return
      if (Array.isArray(item)) item.forEach(walk)
      else out.push(item)
    }
    walk(children)
    return out
  },
  map(children, fn, ctx) {
    if (children == null) return children
    return Children.toArray(children).map((c, i) => fn.call(ctx, c, i))
  },
  forEach(children, fn, ctx) {
    Children.toArray(children).forEach((c, i) => fn.call(ctx, c, i))
  },
  count(children) {
    return Children.toArray(children).length
  },
  only(children) {
    const arr = Children.toArray(children)
    if (arr.length !== 1) throw new Error('React.Children.only expected a single React element child.')
    return arr[0]
  }
}

export class Component {
  constructor(props, context) {
    this.props = props
    this.context = context
    this.state = {}
    this._fiber = null
  }
  setState(partial, callback) {
    const fiber = this._fiber
    if (!fiber) return
    const next = typeof partial === 'function' ? partial(this.state, this.props) : partial
    if (next != null) {
      this.state = { ...this.state, ...next }
    }
    scheduleUpdate(fiber, callback)
  }
  forceUpdate(callback) {
    if (this._fiber) scheduleUpdate(this._fiber, callback)
  }
}
Component.prototype.isReactComponent = {}

export class PureComponent extends Component {
  shouldComponentUpdate(nextProps, nextState) {
    return !shallowEqual(this.props, nextProps) || !shallowEqual(this.state, nextState)
  }
}

export function createContext(defaultValue) {
  const ctx = {
    $$typeof: CONTEXT_TYPE,
    _defaultValue: defaultValue,
    Provider: null,
    Consumer: null
  }
  ctx.Provider = { $$typeof: PROVIDER_TYPE, _context: ctx }
  ctx.Consumer = function Consumer({ children }) {
    const val = useContext(ctx)
    return typeof children === 'function' ? children(val) : null
  }
  return ctx
}

export function memo(type, compare = shallowEqual) {
  return { $$typeof: MEMO_TYPE, type, compare }
}

export function forwardRef(render) {
  return { $$typeof: FORWARD_REF_TYPE, render }
}

export function createRef() {
  return { current: null }
}

export function createPortal(children, container, key = null) {
  return { $$typeof: PORTAL_TYPE, children, container, key }
}

export function Suspense({ children }) {
  return children
}

// ── Hooks state ──────────────────────────────────────────────────────────────

let currentFiber = null
let hookIndex = 0

function nextHook() {
  if (!currentFiber) throw new Error('Hooks can only be called inside a component render')
  const hooks = currentFiber.hooks
  if (hookIndex >= hooks.length) {
    hooks.push({ initialized: false })
  }
  return hooks[hookIndex++]
}

export function useState(initialState) {
  const hook = nextHook()
  const fiber = currentFiber
  if (!hook.initialized) {
    hook.initialized = true
    hook.value = typeof initialState === 'function' ? initialState() : initialState
    hook.setState = action => {
      const next = typeof action === 'function' ? action(hook.value) : action
      if (!Object.is(hook.value, next)) {
        hook.value = next
        scheduleUpdate(fiber)
      }
    }
  }
  return [hook.value, hook.setState]
}

export function useReducer(reducer, initialArg, init) {
  const hook = nextHook()
  const fiber = currentFiber
  hook.reducer = reducer
  if (!hook.initialized) {
    hook.initialized = true
    hook.value = typeof init === 'function' ? init(initialArg) : initialArg
    hook.dispatch = action => {
      const next = hook.reducer(hook.value, action)
      if (!Object.is(hook.value, next)) {
        hook.value = next
        scheduleUpdate(fiber)
      }
    }
  }
  return [hook.value, hook.dispatch]
}

export function useRef(initialValue) {
  const hook = nextHook()
  if (!hook.initialized) {
    hook.initialized = true
    hook.ref = { current: initialValue }
  }
  return hook.ref
}

export function useMemo(factory, deps) {
  const hook = nextHook()
  if (!hook.initialized || !depsEqual(hook.deps, deps)) {
    hook.initialized = true
    hook.deps = deps
    hook.value = factory()
  }
  return hook.value
}

export function useCallback(fn, deps) {
  return useMemo(() => fn, deps)
}

export function useContext(ctx) {
  if (!currentFiber) return ctx._defaultValue
  let f = currentFiber.parent
  while (f) {
    if (f.contextMap && f.contextMap.has(ctx)) {
      return f.contextMap.get(ctx)
    }
    f = f.parent
  }
  return ctx._defaultValue
}

export function useId() {
  const hook = nextHook()
  if (!hook.initialized) {
    hook.initialized = true
    hook.id = `:h${++idCounter}:`
  }
  return hook.id
}

export function useEffect(create, deps) {
  const hook = nextHook()
  if (!hook.initialized || !depsEqual(hook.deps, deps)) {
    hook.initialized = true
    hook.deps = deps
    hook.create = create
    hook.pending = true
    currentFiber.pendingEffects.push(hook)
  }
}

export function useLayoutEffect(create, deps) {
  const hook = nextHook()
  if (!hook.initialized || !depsEqual(hook.deps, deps)) {
    hook.initialized = true
    hook.deps = deps
    hook.create = create
    hook.pending = true
    currentFiber.pendingLayoutEffects.push(hook)
  }
}

export function useImperativeHandle(ref, createHandle, deps) {
  useLayoutEffect(() => {
    const val = createHandle()
    assignRef(ref, val)
    return () => assignRef(ref, null)
  }, deps)
}

export function useSyncExternalStore(subscribe, getSnapshot) {
  const value = getSnapshot()
  const [, force] = useState(0)
  const snapRef = useRef(value)
  snapRef.current = value
  useEffect(() => {
    const check = () => {
      const next = getSnapshot()
      if (!Object.is(snapRef.current, next)) {
        snapRef.current = next
        force(n => n + 1)
      }
    }
    check()
    return subscribe(check)
  }, [subscribe])
  return value
}

export function useTransition() {
  return [false, fn => fn()]
}

export function useDeferredValue(value) {
  return value
}

export function useDebugValue() {}

export function startTransition(fn) {
  fn()
}

// ── Reconciler ───────────────────────────────────────────────────────────────

function shallowEqual(a, b) {
  if (Object.is(a, b)) return true
  if (!a || !b || typeof a !== 'object' || typeof b !== 'object') return false
  const ka = Object.keys(a)
  const kb = Object.keys(b)
  if (ka.length !== kb.length) return false
  for (const k of ka) {
    if (!Object.prototype.hasOwnProperty.call(b, k) || !Object.is(a[k], b[k])) return false
  }
  return true
}

function depsEqual(prev, next) {
  if (!prev || !next || prev.length !== next.length) return false
  for (let i = 0; i < prev.length; i++) {
    if (!Object.is(prev[i], next[i])) return false
  }
  return true
}

function assignRef(ref, value) {
  if (!ref) return
  if (typeof ref === 'function') {
    try { ref(value) } catch (err) { console.error('[react_compat] ref error:', err) }
  } else if (typeof ref === 'object') {
    ref.current = value
  }
}

const dirtyRoots = new Set()
let flushScheduled = false
const pendingPassiveEffects = []

function scheduleUpdate(fiber, callback) {
  let root = fiber
  while (root.parent) root = root.parent
  if (root._unmounted) return
  if (callback) root._callbacks.push(callback)
  dirtyRoots.add(root)
  if (!flushScheduled) {
    flushScheduled = true
    queueMicrotask(flushUpdates)
  }
}

function flushUpdates() {
  flushScheduled = false
  const roots = Array.from(dirtyRoots)
  dirtyRoots.clear()
  for (const root of roots) {
    if (root._unmounted) continue
    const layoutEffects = []
    const passiveEffects = []
    reconcileNode(root.container, root.vnode, root.child, root, false, layoutEffects, passiveEffects)
    for (const h of layoutEffects) runEffectHook(h)
    const cbs = root._callbacks.splice(0)
    for (const cb of cbs) {
      try { cb() } catch (e) { console.error(e) }
    }
    if (passiveEffects.length) {
      pendingPassiveEffects.push(...passiveEffects)
      schedulePassiveEffects()
    }
  }
}

let passiveScheduled = false
function schedulePassiveEffects() {
  if (passiveScheduled) return
  passiveScheduled = true
  setTimeout(() => {
    passiveScheduled = false
    const list = pendingPassiveEffects.splice(0)
    for (const h of list) runEffectHook(h)
  }, 0)
}

function runEffectHook(hook) {
  if (!hook.pending) return
  hook.pending = false
  if (typeof hook.cleanup === 'function') {
    try { hook.cleanup() } catch (err) { console.error('[react_compat] effect cleanup error:', err) }
    hook.cleanup = null
  }
  if (typeof hook.create === 'function') {
    try {
      const res = hook.create()
      if (typeof res === 'function') hook.cleanup = res
    } catch (err) {
      console.error('[react_compat] effect error:', err)
    }
  }
}

function normalizeChildren(raw) {
  const result = []
  const walk = item => {
    if (item == null || typeof item === 'boolean') return
    if (Array.isArray(item)) item.forEach(walk)
    else result.push(item)
  }
  walk(raw)
  return result
}

function collectDomNodes(fiber, out = []) {
  if (!fiber) return out
  if (fiber.portalContainer) return out
  if (fiber.dom) {
    out.push(fiber.dom)
  } else if (fiber.children) {
    for (const c of fiber.children) collectDomNodes(c, out)
  }
  return out
}

function unmountFiber(fiber) {
  if (!fiber) return
  if (fiber.hooks) {
    for (const h of fiber.hooks) {
      if (typeof h.cleanup === 'function') {
        try { h.cleanup() } catch {}
        h.cleanup = null
      }
      h.pending = false
    }
  }
  if (fiber.instance && typeof fiber.instance.componentWillUnmount === 'function') {
    try { fiber.instance.componentWillUnmount() } catch {}
  }
  if (fiber.ref) assignRef(fiber.ref, null)
  if (fiber.children) {
    for (const c of fiber.children) unmountFiber(c)
  }
  if (fiber.dom && fiber.dom.parentNode) {
    fiber.dom.parentNode.removeChild(fiber.dom)
  }
  fiber._unmounted = true
}

function setDomProps(dom, prevProps, nextProps, isSvg) {
  const prev = prevProps || {}
  const next = nextProps || {}
  // Remove old props
  for (const k in prev) {
    if (k === 'children' || k === 'key' || k === 'ref' || k === 'dangerouslySetInnerHTML') continue
    if (!(k in next)) {
      applyProp(dom, k, undefined, prev[k], isSvg)
    }
  }
  // Apply new/changed props
  for (const k in next) {
    if (k === 'children' || k === 'key' || k === 'ref' || k === 'dangerouslySetInnerHTML') continue
    if (prev[k] !== next[k] || k === 'value' || k === 'checked') {
      applyProp(dom, k, next[k], prev[k], isSvg)
    }
  }
  if (next.dangerouslySetInnerHTML?.__html !== prev.dangerouslySetInnerHTML?.__html) {
    dom.innerHTML = next.dangerouslySetInnerHTML?.__html ?? ''
  }
}

function eventNameFor(prop, tagName) {
  if (prop === 'onDoubleClick') return 'dblclick'
  if (prop === 'onChange') {
    if (tagName === 'INPUT' || tagName === 'TEXTAREA') {
      return 'input'
    }
    return 'change'
  }
  return prop.slice(2).toLowerCase()
}

function applyProp(dom, key, value, prevValue, isSvg) {
  if (key.startsWith('on') && key.length > 2) {
    const capture = key.endsWith('Capture')
    const baseKey = capture ? key.slice(0, -7) : key
    const tag = dom.tagName || ''
    const isCheckboxOrRadio = tag === 'INPUT' && (dom.type === 'checkbox' || dom.type === 'radio')
    const ev = (baseKey === 'onChange' && isCheckboxOrRadio) ? 'change' : eventNameFor(baseKey, tag)
    if (!dom.__hermesListeners) dom.__hermesListeners = {}
    const storeKey = `${ev}:${capture}`
    if (dom.__hermesListeners[storeKey]) {
      dom.removeEventListener(ev, dom.__hermesListeners[storeKey], capture)
      delete dom.__hermesListeners[storeKey]
    }
    if (typeof value === 'function') {
      dom.__hermesListeners[storeKey] = value
      dom.addEventListener(ev, value, capture)
    }
    return
  }

  if (key === 'style') {
    if (typeof value === 'string') {
      dom.style.cssText = value
      return
    }
    if (prevValue && typeof prevValue === 'object') {
      for (const sk in prevValue) {
        if (!value || !(sk in value)) {
          if (sk.startsWith('--')) dom.style.removeProperty(sk)
          else dom.style[sk] = ''
        }
      }
    }
    if (value && typeof value === 'object') {
      for (const sk in value) {
        const sv = value[sk]
        if (sv == null || sv === false) {
          if (sk.startsWith('--')) dom.style.removeProperty(sk)
          else dom.style[sk] = ''
        } else if (sk.startsWith('--')) {
          dom.style.setProperty(sk, String(sv))
        } else {
          dom.style[sk] = typeof sv === 'number' && !UNITLESS_PROPS.has(sk) ? `${sv}px` : String(sv)
        }
      }
    }
    return
  }

  if (key === 'className' || key === 'class') {
    if (isSvg) {
      if (value == null || value === false) dom.removeAttribute('class')
      else dom.setAttribute('class', String(value))
    } else {
      dom.className = value == null || value === false ? '' : String(value)
    }
    return
  }

  if (key === 'htmlFor') {
    if (value == null) dom.removeAttribute('for')
    else dom.setAttribute('for', String(value))
    return
  }

  if (key === 'defaultValue') {
    if (dom.value === '' && value != null) dom.value = String(value)
    return
  }
  if (key === 'defaultChecked') {
    if (!dom.__defaultCheckedApplied) {
      dom.__defaultCheckedApplied = true
      dom.checked = Boolean(value)
    }
    return
  }

  if (!isSvg && (key === 'value' || key === 'checked' || key === 'selected' || key === 'disabled' || key === 'indeterminate' || key === 'multiple' || key === 'readOnly' || key === 'srcDoc')) {
    if (key === 'value') {
      const nextVal = value == null ? '' : String(value)
      if (dom.value !== nextVal) dom.value = nextVal
    } else if (key === 'srcDoc') {
      if (dom.srcdoc !== (value ?? '')) dom.srcdoc = value ?? ''
    } else {
      dom[key] = Boolean(value)
    }
    return
  }

  if (value == null || value === false) {
    dom.removeAttribute(key)
  } else if (value === true) {
    dom.setAttribute(key, '')
  } else {
    const attrName = isSvg && key === 'viewBox' ? 'viewBox'
      : isSvg && key === 'preserveAspectRatio' ? 'preserveAspectRatio'
      : key === 'tabIndex' ? 'tabindex'
      : key === 'autoComplete' ? 'autocomplete'
      : key === 'autoFocus' ? 'autofocus'
      : key === 'spellCheck' ? 'spellcheck'
      : key === 'maxLength' ? 'maxlength'
      : key === 'colSpan' ? 'colspan'
      : key === 'rowSpan' ? 'rowspan'
      : key
    dom.setAttribute(attrName, String(value))
  }
}

function sameType(prevFiber, vnode) {
  if (!prevFiber) return false
  if (vnode == null || typeof vnode === 'boolean') return false
  if (typeof vnode === 'string' || typeof vnode === 'number') {
    return prevFiber.kind === 'text'
  }
  if (vnode.$$typeof === PORTAL_TYPE) {
    return prevFiber.kind === 'portal' && prevFiber.portalContainer === vnode.container
  }
  return prevFiber.type === vnode.type && prevFiber.key === (vnode.key ?? null)
}

function reconcileNode(parentDom, vnode, prevFiber, parentFiber, isSvg, layoutEffects, passiveEffects) {
  if (vnode == null || typeof vnode === 'boolean') {
    if (prevFiber) unmountFiber(prevFiber)
    return null
  }

  // Primitive text node
  if (typeof vnode === 'string' || typeof vnode === 'number') {
    const text = String(vnode)
    if (prevFiber && prevFiber.kind === 'text') {
      if (prevFiber.text !== text) {
        prevFiber.text = text
        prevFiber.dom.nodeValue = text
      }
      prevFiber.parent = parentFiber
      return prevFiber
    }
    if (prevFiber) unmountFiber(prevFiber)
    const dom = document.createTextNode(text)
    return { kind: 'text', text, dom, parent: parentFiber, key: null }
  }

  // Portal
  if (vnode.$$typeof === PORTAL_TYPE) {
    const reuse = sameType(prevFiber, vnode)
    if (prevFiber && !reuse) unmountFiber(prevFiber)
    const fiber = reuse ? prevFiber : {
      kind: 'portal',
      type: PORTAL_TYPE,
      key: vnode.key ?? null,
      portalContainer: vnode.container,
      children: [],
      parent: parentFiber
    }
    fiber.parent = parentFiber
    reconcileChildren(vnode.container, normalizeChildren(vnode.children), fiber, false, layoutEffects, passiveEffects)
    return fiber
  }

  const reuse = sameType(prevFiber, vnode)
  if (prevFiber && !reuse) unmountFiber(prevFiber)

  let type = vnode.type

  // Fragment
  if (type === Fragment) {
    const fiber = reuse ? prevFiber : { kind: 'fragment', type: Fragment, key: vnode.key ?? null, children: [], parent: parentFiber }
    fiber.parent = parentFiber
    reconcileChildren(parentDom, normalizeChildren(vnode.props?.children), fiber, isSvg, layoutEffects, passiveEffects)
    return fiber
  }

  // Context Provider
  if (type && typeof type === 'object' && type.$$typeof === PROVIDER_TYPE) {
    const fiber = reuse ? prevFiber : { kind: 'provider', type, key: vnode.key ?? null, children: [], parent: parentFiber, contextMap: new Map() }
    fiber.parent = parentFiber
    fiber.contextMap.set(type._context, vnode.props?.value)
    reconcileChildren(parentDom, normalizeChildren(vnode.props?.children), fiber, isSvg, layoutEffects, passiveEffects)
    return fiber
  }

  // Context object used directly as provider (React 19)
  if (type && typeof type === 'object' && type.$$typeof === CONTEXT_TYPE) {
    const fiber = reuse ? prevFiber : { kind: 'provider', type, key: vnode.key ?? null, children: [], parent: parentFiber, contextMap: new Map() }
    fiber.parent = parentFiber
    fiber.contextMap.set(type, vnode.props?.value)
    reconcileChildren(parentDom, normalizeChildren(vnode.props?.children), fiber, isSvg, layoutEffects, passiveEffects)
    return fiber
  }

  // Memo wrapper
  if (type && typeof type === 'object' && type.$$typeof === MEMO_TYPE) {
    if (reuse && type.compare(prevFiber.props, vnode.props)) {
      prevFiber.parent = parentFiber
      return prevFiber
    }
    const inner = { ...vnode, type: type.type }
    const fiber = reuse ? prevFiber : { kind: 'memo', type, key: vnode.key ?? null, children: [], parent: parentFiber }
    fiber.parent = parentFiber
    fiber.props = vnode.props
    const childFiber = reconcileNode(parentDom, inner, fiber.children[0] || null, fiber, isSvg, layoutEffects, passiveEffects)
    fiber.children = childFiber ? [childFiber] : []
    return fiber
  }

  // ForwardRef
  if (type && typeof type === 'object' && type.$$typeof === FORWARD_REF_TYPE) {
    return reconcileFunction(parentDom, vnode, prevFiber, reuse, parentFiber, isSvg, layoutEffects, passiveEffects, (props, ref) => type.render(props, ref))
  }

  // Function or Class component
  if (typeof type === 'function') {
    if (type.prototype && type.prototype.isReactComponent) {
      return reconcileClass(parentDom, vnode, prevFiber, reuse, parentFiber, isSvg, layoutEffects, passiveEffects)
    }
    return reconcileFunction(parentDom, vnode, prevFiber, reuse, parentFiber, isSvg, layoutEffects, passiveEffects, props => type(props))
  }

  // Host DOM element
  if (typeof type === 'string') {
    const nextSvg = type === 'svg' ? true : (type === 'foreignObject' ? false : isSvg)
    const fiber = reuse ? prevFiber : {
      kind: 'host',
      type,
      key: vnode.key ?? null,
      dom: nextSvg ? document.createElementNS(SVG_NS, type) : document.createElement(type),
      props: {},
      children: [],
      parent: parentFiber
    }
    fiber.parent = parentFiber
    setDomProps(fiber.dom, fiber.props, vnode.props, nextSvg)
    fiber.props = vnode.props
    if (!vnode.props?.dangerouslySetInnerHTML) {
      reconcileChildren(fiber.dom, normalizeChildren(vnode.props?.children), fiber, nextSvg, layoutEffects, passiveEffects)
    }
    if (fiber.ref !== vnode.ref) {
      if (fiber.ref) assignRef(fiber.ref, null)
      fiber.ref = vnode.ref
      if (vnode.ref) assignRef(vnode.ref, fiber.dom)
    }
    return fiber
  }

  return null
}

function reconcileFunction(parentDom, vnode, prevFiber, reuse, parentFiber, isSvg, layoutEffects, passiveEffects, invoke) {
  const fiber = reuse ? prevFiber : {
    kind: 'fn',
    type: vnode.type,
    key: vnode.key ?? null,
    hooks: [],
    children: [],
    pendingEffects: [],
    pendingLayoutEffects: [],
    parent: parentFiber
  }
  fiber.parent = parentFiber
  fiber.props = vnode.props
  fiber.pendingEffects = []
  fiber.pendingLayoutEffects = []

  const prevCurrent = currentFiber
  const prevIndex = hookIndex
  currentFiber = fiber
  hookIndex = 0
  let rendered
  try {
    rendered = invoke(vnode.props || {}, vnode.ref)
  } catch (err) {
    currentFiber = prevCurrent
    hookIndex = prevIndex
    throw err
  }
  currentFiber = prevCurrent
  hookIndex = prevIndex

  reconcileChildren(parentDom, normalizeChildren(rendered), fiber, isSvg, layoutEffects, passiveEffects)
  if (fiber.pendingLayoutEffects.length) layoutEffects.push(...fiber.pendingLayoutEffects)
  if (fiber.pendingEffects.length) passiveEffects.push(...fiber.pendingEffects)
  return fiber
}

function reconcileClass(parentDom, vnode, prevFiber, reuse, parentFiber, isSvg, layoutEffects, passiveEffects) {
  const Ctor = vnode.type
  const fiber = reuse ? prevFiber : {
    kind: 'class',
    type: Ctor,
    key: vnode.key ?? null,
    instance: null,
    children: [],
    parent: parentFiber
  }
  fiber.parent = parentFiber
  let mountedNow = false
  if (!fiber.instance) {
    fiber.instance = new Ctor(vnode.props || {})
    fiber.instance._fiber = fiber
    mountedNow = true
  } else {
    fiber.instance.props = vnode.props || {}
  }

  let rendered = null
  try {
    rendered = fiber.instance.render()
    reconcileChildren(parentDom, normalizeChildren(rendered), fiber, isSvg, layoutEffects, passiveEffects)
  } catch (err) {
    if (typeof Ctor.getDerivedStateFromError === 'function' || typeof fiber.instance.componentDidCatch === 'function') {
      if (typeof Ctor.getDerivedStateFromError === 'function') {
        const nextState = Ctor.getDerivedStateFromError(err)
        if (nextState != null) fiber.instance.state = { ...fiber.instance.state, ...nextState }
      }
      if (typeof fiber.instance.componentDidCatch === 'function') {
        try { fiber.instance.componentDidCatch(err, { componentStack: '' }) } catch {}
      }
      rendered = fiber.instance.render()
      reconcileChildren(parentDom, normalizeChildren(rendered), fiber, isSvg, layoutEffects, passiveEffects)
    } else {
      throw err
    }
  }
  if (mountedNow && typeof fiber.instance.componentDidMount === 'function') {
    layoutEffects.push({ pending: true, create: () => fiber.instance.componentDidMount() })
  }
  return fiber
}

function reconcileChildren(parentDom, nextVNodes, parentFiber, isSvg, layoutEffects, passiveEffects) {
  const prevChildren = parentFiber.children || []
  const keyedPrev = new Map()
  const unkeyedPrev = []

  for (const child of prevChildren) {
    if (child && child.key != null) {
      keyedPrev.set(child.key, child)
    } else if (child) {
      unkeyedPrev.push(child)
    }
  }

  const nextChildren = []
  let unkeyedCursor = 0

  for (let i = 0; i < nextVNodes.length; i++) {
    const vn = nextVNodes[i]
    let matched = null
    if (vn && typeof vn === 'object' && vn.key != null) {
      matched = keyedPrev.get(vn.key) || null
      if (matched) keyedPrev.delete(vn.key)
    } else if (unkeyedCursor < unkeyedPrev.length) {
      matched = unkeyedPrev[unkeyedCursor++]
    }
    const childFiber = reconcileNode(parentDom, vn, matched, parentFiber, isSvg, layoutEffects, passiveEffects)
    if (childFiber) nextChildren.push(childFiber)
  }

  // Unmount unused previous children
  for (const leftover of keyedPrev.values()) unmountFiber(leftover)
  for (let i = unkeyedCursor; i < unkeyedPrev.length; i++) unmountFiber(unkeyedPrev[i])

  parentFiber.children = nextChildren

  // Sync DOM order when parentFiber owns a real DOM container (host / root / portal)
  if (parentFiber.kind === 'host' || parentFiber.kind === 'root' || parentFiber.kind === 'portal') {
    const desired = []
    for (const c of nextChildren) collectDomNodes(c, desired)
    let cursor = parentDom.firstChild
    for (const node of desired) {
      if (node !== cursor) {
        parentDom.insertBefore(node, cursor)
      } else {
        cursor = cursor.nextSibling
      }
    }
  }
}

export function createRoot(container) {
  const root = {
    kind: 'root',
    container,
    vnode: null,
    child: null,
    children: [],
    parent: null,
    _callbacks: [],
    _unmounted: false
  }
  return {
    render(vnode) {
      root.vnode = vnode
      const layoutEffects = []
      const passiveEffects = []
      const child = reconcileNode(container, vnode, root.child, root, false, layoutEffects, passiveEffects)
      root.child = child
      root.children = child ? [child] : []
      // Ensure DOM nodes are attached in container
      const desired = collectDomNodes(child)
      let cursor = container.firstChild
      for (const node of desired) {
        if (node !== cursor) container.insertBefore(node, cursor)
        else cursor = cursor.nextSibling
      }
      for (const h of layoutEffects) runEffectHook(h)
      if (passiveEffects.length) {
        pendingPassiveEffects.push(...passiveEffects)
        schedulePassiveEffects()
      }
    },
    unmount() {
      root._unmounted = true
      if (root.child) unmountFiber(root.child)
      root.child = null
      root.children = []
      container.innerHTML = ''
    }
  }
}

const ReactDefault = {
  Fragment,
  Component,
  PureComponent,
  Children,
  Suspense,
  createElement,
  cloneElement,
  isValidElement,
  createContext,
  createRef,
  memo,
  forwardRef,
  createPortal,
  startTransition,
  useState,
  useReducer,
  useRef,
  useMemo,
  useCallback,
  useContext,
  useId,
  useEffect,
  useLayoutEffect,
  useImperativeHandle,
  useSyncExternalStore,
  useTransition,
  useDeferredValue,
  useDebugValue,
  version: '19.0.0-hermes-mobile'
}

export default ReactDefault
