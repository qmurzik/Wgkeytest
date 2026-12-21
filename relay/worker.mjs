const ID = /^[A-Za-z0-9_-]{43}$/;
const TOKEN = /^Bearer ([A-Za-z0-9_-]{43})$/;
const RESULTS = new Set(['done','invalid','unauthorized','expired_subscription','network','failed','cancelled']);
const HEADERS = {
  'Cache-Control':'no-store', 'Referrer-Policy':'no-referrer',
  'X-Content-Type-Options':'nosniff', 'X-Frame-Options':'DENY',
  'Content-Security-Policy':"default-src 'none'; script-src 'self'; style-src 'unsafe-inline'; connect-src 'self'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'",
  'Permissions-Policy':'camera=(), microphone=(), geolocation=()'
};
class HttpError extends Error {constructor(status) {super('request rejected');this.status=status;}}
const reply = (data,status=200) => Response.json(data,{status,headers:HEADERS});
async function hash(value) {
  const b=await crypto.subtle.digest('SHA-256',new TextEncoder().encode(value));
  return Array.from(new Uint8Array(b),v=>v.toString(16).padStart(2,'0')).join('');
}
async function jsonBody(request) {
  if(!request.headers.get('Content-Type')?.toLowerCase().startsWith('application/json'))throw new HttpError(415);
  if(!request.body)throw new HttpError(400);
  const reader=request.body.getReader();const chunks=[];let total=0;
  try {
    while(true) {const {done,value}=await reader.read();if(done)break;total+=value.byteLength;if(total>48000){await reader.cancel();throw new HttpError(413);}chunks.push(value);}
  } finally {reader.releaseLock();}
  const all=new Uint8Array(total);let offset=0;
  for(const chunk of chunks){all.set(chunk,offset);offset+=chunk.length;}
  try {return JSON.parse(new TextDecoder('utf-8',{fatal:true}).decode(all));}catch {throw new HttpError(400);}
}
function envelope(value) {
  if(!value||typeof value!=='object'||Array.isArray(value)||Object.keys(value).sort().join(',')!=='ciphertext,nonce,pk')throw new HttpError(400);
  const valid=(text,n,min=n)=>typeof text==='string' && text.length>=min && text.length<=n && /^[A-Za-z0-9_-]+$/.test(text);
  if(!valid(value.pk,122)||!valid(value.nonce,16)||!valid(value.ciphertext,43712,23))throw new HttpError(400);
  return JSON.stringify(value);
}
/** Stateless Worker; capabilities are hashed and all state transitions are atomic D1 batches. */
export function createRelay({page,client,clock=Date.now}) {
  return {
    async fetch(request,env) {
      try {
        const url=new URL(request.url);const path=url.pathname;
        if(request.method==='POST' && path==='/maintenance/prune') {
          const origin=request.headers.get('Origin');if(origin && origin!==url.origin)throw new HttpError(403);
          const now=clock();
          await env.DB.batch([env.DB.prepare('DELETE FROM sessions WHERE expires_at <= ?').bind(now),env.DB.prepare('DELETE FROM limits WHERE expires_at <= ?').bind(now)]);
          return reply({ok:true});
        }
        if(request.method==='GET' && path==='/health')return reply({ok:true,service:'wgkeytest-pairing'});
        if(request.method==='GET' && path==='/')return new Response('<!doctype html><meta charset="utf-8"><title>WGKeyTest TV</title><h1>WGKeyTest TV</h1><p>Создайте QR в приложении на телевизоре и отсканируйте его телефоном.</p>',{headers:{...HEADERS,'Content-Type':'text/html; charset=utf-8'}});
        if(request.method==='GET' && /^\/pair\/[A-Za-z0-9_-]{43}$/.test(path))return new Response(page,{headers:{...HEADERS,'Content-Type':'text/html; charset=utf-8'}});
        if(request.method==='GET' && path==='/pair.js')return new Response(client,{headers:{...HEADERS,'Content-Type':'application/javascript; charset=utf-8'}});
        const match=/^\/api\/([A-Za-z0-9_-]{43})(?:\/(message|confirm|result))?$/.exec(path);
        if(!match)throw new HttpError(404);
        const [,id,action='']=match;
        const token=TOKEN.exec(request.headers.get('Authorization')||'')?.[1];if(!token)throw new HttpError(401);
        const origin=request.headers.get('Origin');if(origin && origin!==url.origin)throw new HttpError(403);
        const capability=await hash(token);const now=clock();const db=env.DB;
        const p=(sql,...args)=>db.prepare(sql).bind(...args);
        const cleanup=p('DELETE FROM sessions WHERE expires_at <= ?',now);
        if(request.method==='PUT' && !action) {
          const bucket=await hash((request.headers.get('CF-Connecting-IP')||'unknown')+':'+Math.floor(now/60000));
          const results=await db.batch([
            cleanup,p('DELETE FROM limits WHERE expires_at <= ?',now),
            p('INSERT INTO limits(bucket,count,expires_at) VALUES (?,1,?) ON CONFLICT(bucket) DO UPDATE SET count=count+1 RETURNING count',bucket,now+120000),
            p("INSERT OR IGNORE INTO sessions(id,owner_hash,expires_at) SELECT ?,?,? WHERE (SELECT count FROM limits WHERE bucket=?) <= 20",id,capability,now+120000,bucket)
          ]);
          if(results[2].results[0].count>20)throw new HttpError(429);
          if(results[3].meta.changes!==1)throw new HttpError(409);
          return reply({expiresIn:120});
        }
        if(request.method==='POST' && action==='message') {
          const data=envelope(await jsonBody(request));
          const results=await db.batch([cleanup,p("UPDATE sessions SET receipt_hash=?,envelope=?,state='confirmation' WHERE id=? AND receipt_hash IS NULL AND claimed=0 AND state='waiting' AND expires_at>?",capability,data,id,now)]);
          if(results[1].meta.changes!==1)throw new HttpError(409);
          return reply({status:'confirmation'});
        }
        if(request.method==='GET' && action==='message') {
          const results=await db.batch([
            cleanup,p('SELECT envelope,claimed,state FROM sessions WHERE id=? AND owner_hash=? AND expires_at>?',id,capability,now),
            p('UPDATE sessions SET claimed=1,envelope=NULL WHERE id=? AND owner_hash=? AND claimed=0 AND envelope IS NOT NULL AND expires_at>?',id,capability,now)
          ]);
          const row=results[1].results[0];if(!row)throw new HttpError(404);
          return reply({status:row.state,envelope:results[2].meta.changes===1?JSON.parse(row.envelope):null});
        }
        if(request.method==='POST' && action==='confirm') {
          const results=await db.batch([cleanup,p("UPDATE sessions SET state='applying',expires_at=? WHERE id=? AND owner_hash=? AND claimed=1 AND state='confirmation' AND expires_at>?",now+60000,id,capability,now)]);
          if(results[1].meta.changes!==1)throw new HttpError(409);
          return reply({status:'applying'});
        }
        if(request.method==='POST' && action==='result') {
          const data=await jsonBody(request);
          if(!data||Object.keys(data).join(',')!=='status'||!RESULTS.has(data.status))throw new HttpError(400);
          const results=await db.batch([cleanup,p("UPDATE sessions SET state=?,envelope=NULL,expires_at=? WHERE id=? AND owner_hash=? AND receipt_hash IS NOT NULL AND state IN ('confirmation','applying') AND expires_at>?",data.status,now+60000,id,capability,now)]);
          if(results[1].meta.changes!==1)throw new HttpError(409);
          return reply({status:data.status});
        }
        if(request.method==='GET' && action==='result') {
          const results=await db.batch([cleanup,p('SELECT state FROM sessions WHERE id=? AND receipt_hash=? AND expires_at>?',id,capability,now)]);
          const row=results[1].results[0];if(!row)throw new HttpError(404);
          return reply({status:row.state});
        }
        if(request.method==='DELETE' && !action) {
          const results=await db.batch([
            cleanup,p('DELETE FROM sessions WHERE id=? AND owner_hash=? AND receipt_hash IS NULL',id,capability),
            p("UPDATE sessions SET state='cancelled',envelope=NULL,expires_at=? WHERE id=? AND owner_hash=? AND receipt_hash IS NOT NULL AND state IN ('confirmation','applying')",now+60000,id,capability)
          ]);
          if(results[1].meta.changes+results[2].meta.changes===0)throw new HttpError(404);
          return reply({status:'cancelled'});
        }
        throw new HttpError(405);
      } catch(error) {
        if(error instanceof HttpError)return reply({error:'request_rejected'},error.status);
        console.error(JSON.stringify({event:'relay_failure'}));
        return reply({error:'unavailable'},503);
      }
    },
    async scheduled(_controller,env) {
      const now=clock();
      await env.DB.batch([env.DB.prepare('DELETE FROM sessions WHERE expires_at <= ?').bind(now),env.DB.prepare('DELETE FROM limits WHERE expires_at <= ?').bind(now)]);
    }
  };
}
