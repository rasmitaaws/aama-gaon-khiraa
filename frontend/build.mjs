// npm run build  -> dist/       the real website, served by the Java backend
// npm run demo   -> dist-demo/  a demo with sample data that needs no backend
import { build } from 'esbuild';
import { cpSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
const demo = process.argv[2] === 'demo', out = demo ? 'dist-demo' : 'dist';
rmSync(out, { recursive: true, force: true }); mkdirSync(out);
await build({ entryPoints: { app: 'src/main.jsx' }, bundle: true, minify: true, outdir: out, jsx: 'automatic', target: 'es2020', define: { 'process.env.NODE_ENV': '"production"' } });
let page = readFileSync('index.html', 'utf8');
if (demo) {
  page = page.replace('<script src="app.js">', '<script src="core.js"></script><script src="demo-data.js"></script><script src="app.js">').replace(/<link rel="manifest"[^>]*>/, '')
    .replace('</title>', '</title><meta name="claude:search" content="Milk and paneer subscription website for a village dairy with a mobile milk ATM. Customers scan a QR code, install, register, subscribe or unsubscribe, and pay from a prepaid wallet. Farmers see milk quality, price and bills. An admin side runs deliveries, wallets, milk collection, farmer bills and a QR poster. Blue and white with yellow, and a night to morning picture. Also called a milk delivery app or dairy management system.">');
  cpSync('demo', out, { recursive: true }); for (const f of ['logo.png', 'icon-192.png']) cpSync('public/' + f, out + '/' + f);
} else {
  cpSync('public', out, { recursive: true });
  // On Netlify, /api goes on to the Java backend, so the browser sees one website.
  if (process.env.NETLIFY && !process.env.API_URL) throw new Error('Set API_URL in Netlify to the address of the Java backend, such as https://my-dairy.onrender.com');
  if (process.env.API_URL) writeFileSync(out + '/_redirects', `/api/*  ${process.env.API_URL.replace(/\/+$/, '')}/api/:splat  200\n`);
  writeFileSync(out + '/_headers', `/*
  X-Content-Type-Options: nosniff
  X-Frame-Options: DENY
  Referrer-Policy: same-origin
  Cache-Control: no-cache
  Content-Security-Policy: default-src 'none'; script-src 'self'; connect-src 'self'; manifest-src 'self'; worker-src 'self'; img-src 'self' data:; style-src 'self' 'unsafe-inline' https://fonts.googleapis.com; font-src https://fonts.gstatic.com; form-action 'self'; base-uri 'none'; frame-ancestors 'none'
`);
}
writeFileSync(out + '/index.html', page);
console.log('Built ' + out);
