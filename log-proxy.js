/* Nova — relais de journal vers GitHub (Cloudflare Worker).
   Le jeton GitHub reste ici, jamais dans la page.

   Déploiement :
   1. Créez un Worker sur dash.cloudflare.com, collez ce fichier.
   2. Variables (Settings → Variables and Secrets) :
      GITHUB_TOKEN  jeton fin, droit "Contents: Read and write" sur le dépôt
      GITHUB_REPO   RxZen-EXP/AI-Chat
      LOG_KEY       une phrase longue de votre choix
   3. Dans Nova : Personnalisation → Journal → adresse du Worker + LOG_KEY.
   4. Le fichier logs/runtime.log est créé au premier envoi.

   Routes :
   POST /   corps { key, lines[] }  ajoute les lignes au journal
   GET  /   renvoie le journal (pour lecture rapide)
*/

const FILE = 'logs/runtime.log';
const MAX_BYTES = 300 * 1024;   // au-delà, on garde la fin
const MAX_LINES = 4000;

function cors(extra) {
  return {
    'Access-Control-Allow-Origin': '*',
    'Access-Control-Allow-Headers': 'content-type',
    'Access-Control-Allow-Methods': 'GET, POST, OPTIONS',
    ...extra
  };
}

async function readLog(env) {
  const url = 'https://api.github.com/repos/' + env.GITHUB_REPO + '/contents/' + FILE;
  const r = await fetch(url, {
    headers: {
      'Authorization': 'Bearer ' + env.GITHUB_TOKEN,
      'Accept': 'application/vnd.github+json',
      'User-Agent': 'nova-log-proxy'
    }
  });
  if (r.status === 404) return { text: '', sha: null };
  if (!r.ok) throw new Error('GitHub GET ' + r.status);
  const j = await r.json();
  const text = atob(j.content.replace(/\n/g, ''));
  const bytes = Uint8Array.from(text, c => c.charCodeAt(0));
  return { text: new TextDecoder().decode(bytes), sha: j.sha };
}

async function writeLog(env, text, sha) {
  let t = text;
  if (t.length > MAX_BYTES) t = t.slice(-MAX_BYTES);
  const lines = t.split('\n');
  if (lines.length > MAX_LINES) t = lines.slice(-MAX_LINES).join('\n');
  const body = {
    message: 'log: erreurs Nova',
    content: btoa(unescape(encodeURIComponent(t))),
    branch: 'main'
  };
  if (sha) body.sha = sha;
  const r = await fetch('https://api.github.com/repos/' + env.GITHUB_REPO + '/contents/' + FILE, {
    method: 'PUT',
    headers: {
      'Authorization': 'Bearer ' + env.GITHUB_TOKEN,
      'Accept': 'application/vnd.github+json',
      'Content-Type': 'application/json',
      'User-Agent': 'nova-log-proxy'
    },
    body: JSON.stringify(body)
  });
  if (!r.ok) throw new Error('GitHub PUT ' + r.status + ' ' + (await r.text()).slice(0, 200));
  return r.json();
}

export default {
  async fetch(req, env) {
    if (req.method === 'OPTIONS') return new Response(null, { status: 204, headers: cors() });
    try {
      if (req.method === 'GET') {
        const { text } = await readLog(env);
        return new Response(text || '(journal vide)\n', { headers: cors({ 'Content-Type': 'text/plain; charset=utf-8' }) });
      }
      if (req.method !== 'POST') return new Response('POST only', { status: 405, headers: cors() });
      const body = await req.json().catch(() => ({}));
      if (!env.LOG_KEY || body.key !== env.LOG_KEY) {
        return new Response('forbidden', { status: 403, headers: cors() });
      }
      const lines = Array.isArray(body.lines) ? body.lines.slice(-200) : [];
      if (!lines.length) return new Response('empty', { status: 400, headers: cors() });
      const { text, sha } = await readLog(env);
      const stamp = new Date().toISOString();
      const block = lines.map(l => String(l)).join('\n');
      const next = (text || '') + (text && !text.endsWith('\n') ? '\n' : '') +
        '# ' + stamp + ' (' + lines.length + ' ligne' + (lines.length > 1 ? 's' : '') + ')\n' + block + '\n';
      await writeLog(env, next, sha);
      return new Response(JSON.stringify({ ok: true, lines: lines.length }), { headers: cors({ 'Content-Type': 'application/json' }) });
    } catch (e) {
      return new Response(JSON.stringify({ ok: false, error: String(e && e.message || e) }), {
        status: 500, headers: cors({ 'Content-Type': 'application/json' })
      });
    }
  }
};
