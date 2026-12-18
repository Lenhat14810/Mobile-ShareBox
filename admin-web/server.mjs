// Run with node admin-web/server.mjs. Only explicitly listed assets are served.
import {createServer} from 'node:http';
import {readFileSync} from 'node:fs';

const read = path => readFileSync(new URL(path,import.meta.url));
let properties = '';
try { properties = read('../local.properties').toString(); }
catch (e) { if(e.code !== 'ENOENT') throw e; }
const key = process.env.SUPABASE_PUBLISHABLE_KEY ||
    properties.match(/^supabase\.publishableKey\s*=\s*(sb_publishable_[\w-]+)\s*$/m)?.[1];
const url = 'https://eonfzgegfdlppsifiqge.supabase.co';
if (!/^sb_publishable_[\w-]+$/.test(key)) throw Error('Cần SUPABASE_PUBLISHABLE_KEY của ShareBox.');
const files = new Map([
    ['/', ['text/html; charset=utf-8','index.html']],
    ['/styles.css',['text/css','styles.css']],
    ['/api.js',['text/javascript','api.js']],
    ['/assets/supabase-2.120.1.js',['text/javascript','assets/supabase-2.120.1.js']],
    ['/app.js',['text/javascript','app.js']],
    ['/assets/sharebox_logo.png',['image/png','assets/sharebox_logo.png']],
    ['/config.json',['application/json',null]]
]);
const port = Number(process.env.PORT || 4173);
createServer((req,res) => {
    const entry = files.get(req.url.split('?')[0]);
    if(!entry || req.method !== 'GET' || req.headers.host !== '127.0.0.1:'+port) {
        res.writeHead(404).end(); return;
    }
    res.writeHead(200,{
        'Content-Type':entry[0], 'Cache-Control':'no-store',
        'Referrer-Policy':'no-referrer', 'X-Content-Type-Options':'nosniff',
        'Content-Security-Policy':"default-src 'self'; img-src 'self' blob:; connect-src 'self' "+url+
            "; object-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'"
    });
    res.end(entry[1] ? read(entry[1]) : JSON.stringify({url,key}));
}).listen(port,'127.0.0.1',()=>console.log('ShareBox Admin http://127.0.0.1:'+port));
