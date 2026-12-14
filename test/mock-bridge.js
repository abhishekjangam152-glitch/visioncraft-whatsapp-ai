window.Android = new Proxy({}, { get: (t, m) => (...args) => {
  const x = new XMLHttpRequest(); x.open('POST', '/call/' + m, false); x.send(JSON.stringify(args));
  const r = x.responseText;
  if (r.startsWith('EV:')) { const i = r.indexOf(':', 3); const ev = r.slice(3, i), d = r.slice(i + 1); setTimeout(() => window.onNative(ev, d), 300); return ''; }
  return r;
}});
