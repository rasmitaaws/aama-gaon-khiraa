/* Talks to the Java backend. In the demo build, window.DairyCore answers in the browser instead. */
export const DEMO = !!window.DairyCore;
/** True inside the installed phone app. Customers and farmers use only the app; the website is for dairy staff. */
export const IN_APP = DEMO || matchMedia('(display-mode: standalone)').matches || navigator.standalone === true;
const KEY = 'fresh-milk-demo-6';
let core, user = null;

export function resetDemo(fresh = true) {
  let S;
  try { S = !fresh && JSON.parse(localStorage.getItem(KEY)); } catch { /* storage is blocked */ }
  core = window.DairyCore.create(S && S.settings ? S : window.demoData(window.DairyCore), () => {});
  user = null;
}
export function viewAs(role) { user = core.state.users.find(u => u.role === role) || null; }
if (DEMO) resetDemo(false);

/** Free hosts put the backend to sleep when nobody uses it. Opening the site wakes it, which can take a minute or two.
    Only the harmless first question is repeated, never an order or a payment. */
const pause = ms => new Promise(r => setTimeout(r, ms));
async function ask(url, options) {
  for (let left = url.endsWith('/home') ? 12 : 0; ; left--) {
    let r;
    try { r = await fetch(url, options); } catch (e) { if (left <= 0) throw e; }
    if (r && (left <= 0 || r.status < 500 || r.headers.get('content-type')?.includes('json'))) return r;
    dispatchEvent(new Event('waking')); await pause(4000);
  }
}

export async function api(action, data = {}) {
  if (DEMO) {
    let out;
    if (action === 'signup') user = core.addUser(data);
    else if (action === 'logout') user = null;
    else out = core.run(user, action, data);
    try { localStorage.setItem(KEY, JSON.stringify(core.state)); } catch { /* storage is blocked */ }
    return structuredClone(out ?? {});
  }
  let answer, ok;
  try {
    const r = await ask('/api/' + action, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data) });
    ok = r.ok; answer = await r.json();
  } catch { throw new Error('No connection to the dairy. Check your internet and try again.'); }
  if (!ok) throw new Error(answer.error);
  return answer;
}
