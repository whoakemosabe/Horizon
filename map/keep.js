// What the map remembers between visits, so it opens with something to show, also without a connection.
const base = globalThis.caches?.open('base').catch(() => null)
const wait = (ms) => new Promise((r) => setTimeout(r, ms))

export async function tries(url, options, times = 4) {
  for (let i = 1; ; i++) {
    try {
      const r = await fetch(url, { signal: AbortSignal.timeout(i * 5000), ...options })
      if (r.ok || r.status === 404 || r.status === 204) return r
      throw new Error(r.status + ' ' + url)
    } catch (e) {
      if (i >= times || navigator.onLine === false) throw e
      await wait(500 * i * i)
    }
  }
}

/** Kept first, then the network. With [renew] the kept one is used now and replaced for the next time. */
export async function kept(url, { renew = false } = {}) {
  const box = await base, old = await box?.match(url)
  const fresh = async () => {
    const r = await tries(url)
    if (r.status === 200) box?.put(url, r.clone()).catch(() => {})
    return r
  }
  if (!old) return fresh()
  if (renew) fresh().catch(() => {})
  return old
}
export async function tidyBase() {
  const box = await base, keys = (await box?.keys()) ?? []
  if (keys.length > 700) await Promise.all(keys.slice(0, 300).map((k) => box.delete(k)))
}

const db = new Promise((done) => {
  try {
    const r = indexedDB.open('horizon', 1)
    r.onupgradeneeded = () => r.result.createObjectStore('data').createIndex('t', 't')
    r.onsuccess = () => done(r.result)
    r.onerror = () => done(null)
  } catch { done(null) }
})
const ask = (mode, act) => db.then((d) => d && new Promise((done) => {
  try {
    const r = act(d.transaction('data', mode).objectStore('data'))
    r.onsuccess = () => done(r.result)
    r.onerror = () => done(null)
  } catch { done(null) }
}))
/** { t, v }: when it was kept, and what. */
export const recall = (key) => ask('readonly', (s) => s.get(key))
export const remember = (key, v) => ask('readwrite', (s) => s.put({ t: Date.now(), v }, key))
export async function tidyData(hours = 12) {
  const d = await db
  if (!d) return
  const c = d.transaction('data', 'readwrite').objectStore('data').index('t').openCursor(IDBKeyRange.upperBound(Date.now() - hours * 3600000))
  c.onsuccess = () => { if (c.result) { c.result.delete(); c.result.continue() } }
}
