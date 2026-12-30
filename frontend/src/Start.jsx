import { useMemo, useRef } from 'react';
import { DEMO, IN_APP } from './api.js';
import { qr } from './qr.js';
import { Button, Page, Section, useApp } from './ui.jsx';

const NAME = 'Aama Gaon Khira', ODIA = 'ଆମ ଗାଁ କ୍ଷୀର';

function Code({ link }) {
  const dots = useMemo(() => qr(link), [link]), n = dots.length;
  return <svg xmlns="http://www.w3.org/2000/svg" width="400" height="400" viewBox={`0 0 ${n + 8} ${n + 8}`} shapeRendering="crispEdges" role="img" aria-label={'QR code for ' + link}><path fill="#fff" d={`M0 0h${n + 8}v${n + 8}H0z`} /><path fill="#0B3F88" d={dots.flatMap((r, y) => r.map((on, x) => on ? `M${x + 4} ${y + 4}h1v1h-1z` : '')).join('')} /></svg>;
}

/** Where the QR code on the tanker leads: install, register, subscribe. */
export function Start() {
  const { home, install, go } = useApp(), ios = /iPhone|iPad/.test(navigator.userAgent), phone = matchMedia('(pointer: coarse)').matches, open = home.settings.orderingOpen;
  return <div className="band"><div className="wrap narrow"><div><p className="odia">{ODIA}</p><h1>{NAME}</h1></div><p>Village milk and paneer in Bhubaneswar, from Sree Jagannath Fresh Milk. Everything happens in our phone app.</p>
    <ol className="card guide">
      <li className={IN_APP && !DEMO ? 'done' : ''}><h3>Install the app</h3>{DEMO ? <p>On the real website this step puts the app on the phone.</p> : IN_APP ? <p>Done. You are in the app.</p> : <>
        <p>{ios ? 'In Safari, tap Share, then Add to Home Screen.' : install ? 'It is free and opens from its own icon.' : phone ? 'In Chrome, open the menu and tap Install app or Add to Home screen.' : 'Scan this code with your phone.'}</p>{install && <div><Button main onClick={install}>Install the app</Button></div>}{!phone && <div className="scan"><Code link={location.origin + '/#start'} /></div>}</>}</li>
      <li><h3>Register</h3><p>{!IN_APP && 'Open the app from its new icon. '}Give your name, mobile number and address. Choose home delivery or pickup at the tanker.</p>{IN_APP && <div><Button main onClick={() => go('join')}>Register</Button></div>}</li>
      <li><h3>Subscribe</h3><p>{open ? 'Pick milk or paneer and your days, then add money to your wallet. You can unsubscribe any time.' : 'Ordering opens soon. Register now and subscribe as soon as it does.'}</p></li>
    </ol>{IN_APP && <p>Already registered? <a href="#sign-in">Sign in</a></p>}</div></div>;
}

/** The poster the dairy prints for the tanker and its stops. */
export function Poster() {
  const { toast } = useApp(), box = useRef(), link = DEMO ? 'https://example.com/#start' : location.origin + '/#start';
  const save = async () => {
    const image = new Image(), url = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(new XMLSerializer().serializeToString(box.current.querySelector('svg')));
    try { await new Promise((ok, no) => { image.onload = ok; image.onerror = no; image.src = url; }); } catch { return toast('The picture could not be made. Use Print instead.', true); }
    const c = document.createElement('canvas'); c.width = c.height = qr(link).length * 40 + 320; const x = c.getContext('2d'); x.imageSmoothingEnabled = false; x.drawImage(image, 0, 0, c.width, c.height);
    const a = document.createElement('a'); a.href = c.toDataURL('image/png'); a.download = 'aama-gaon-khira-qr.png'; a.click();
  };
  return <Page title="QR poster" note="Put it on the tanker and at each stop. Scanning it leads people to install, register and subscribe.">
    <Section>{DEMO ? <p>This is a sample code. The real website makes the code for its own address, with buttons to print it or save it.</p> : <><p>The code opens <b>{link}</b>. Print it only after the website is at its final address, because the code never changes.</p><div className="acts"><Button main onClick={() => print()}>Print the poster</Button><Button onClick={save}>Save the QR code as a picture</Button></div></>}</Section>
    <div className="poster" ref={box}><p className="odia">{ODIA}</p><h2>{NAME}</h2><p>Village milk at your home by morning</p>
      <Code link={link} />
      <h3>Scan to start</h3><p>1. Install the app&ensp; 2. Register&ensp; 3. Subscribe</p><p className="hint">Sree Jagannath Fresh Milk</p></div></Page>;
}
