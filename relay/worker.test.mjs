import {test} from 'node:test';
import assert from 'node:assert/strict';
import {DatabaseSync} from 'node:sqlite';
import {readFileSync} from 'node:fs';
import {createRelay} from './worker.mjs';

function fixture() {
  const sqlite=new DatabaseSync(':memory:');sqlite.exec(readFileSync(new URL('./schema.sql',import.meta.url),'utf8'));
  const DB={
    prepare(sql) {let args=[];return {bind(...values){args=values;return this;},sql,get args(){return args;}};},
    async batch(statements) {
      sqlite.exec('BEGIN');
      try {
        const result=statements.map(({sql,args})=>{
          const s=sqlite.prepare(sql);const returns=s.columns().length>0;
          const rows=returns?s.all(...args):[];const run=returns?null:s.run(...args);
          const changes=run?.changes??sqlite.prepare('SELECT changes() AS n').get().n;
          return {results:rows,meta:{changes:Number(changes)}};
        });
        sqlite.exec('COMMIT');return result;
      } catch(e) {sqlite.exec('ROLLBACK');throw e;}
    }
  };
  let now=1000000;
  const worker=createRelay({page:'<html>pair</html>',client:'phone()',clock:()=>now});
  const id='A'.repeat(43),owner='B'.repeat(43),receipt='C'.repeat(43);
  async function req(method,action='',token=owner,body,headers={}) {
    const request=new Request('https://relay.example/api/'+id+(action?'/'+action:''),{
      method,headers:{Authorization:'Bearer '+token,...(body===undefined?{}:{'Content-Type':'application/json'}),...headers},
      body:body===undefined?undefined:JSON.stringify(body)
    });
    const response=await worker.fetch(request,{DB});return {status:response.status,body:await response.json()};
  }
  return {req,sqlite,worker,DB,owner,receipt,advance(ms){now+=ms;}};
}
const payload={pk:'a'.repeat(122),nonce:'b'.repeat(16),ciphertext:'c'.repeat(32)};

test('one-time delivery, owner confirmation, sender receipt, no plaintext capabilities',async()=>{
  const f=fixture();assert.equal((await f.req('PUT')).status,200);
  assert.equal((await f.req('GET','message','D'.repeat(43))).status,404);
  assert.deepEqual((await f.req('GET','message')).body,{status:'waiting',envelope:null});
  assert.equal((await f.req('POST','message',f.receipt,payload)).status,200);
  assert.equal((await f.req('POST','message','D'.repeat(43),payload)).status,409);
  assert.equal((await f.req('GET','result',f.receipt)).body.status,'confirmation');
  const [a,b]=await Promise.all([f.req('GET','message'),f.req('GET','message')]);
  assert.equal([a,b].filter(r=>r.body.envelope!==null).length,1);
  assert.deepEqual([a,b].find(r=>r.body.envelope!==null).body.envelope,payload);
  const row=f.sqlite.prepare('SELECT * FROM sessions').get();assert.equal(row.envelope,null);assert.notEqual(row.owner_hash,f.owner);assert.notEqual(row.receipt_hash,f.receipt);
  assert.equal((await f.req('POST','confirm')).body.status,'applying');
  assert.equal((await f.req('POST','result',f.owner,{status:'done'})).status,200);
  assert.equal((await f.req('GET','result',f.receipt)).body.status,'done');
  assert.equal((await f.req('GET','result',f.owner)).status,404);
});

test('expired ciphertext cannot be claimed and is removed',async()=>{
  const f=fixture();await f.req('PUT');await f.req('POST','message',f.receipt,payload);
  f.advance(120001);assert.equal((await f.req('GET','message')).status,404);
  assert.equal(f.sqlite.prepare('SELECT count(*) AS n FROM sessions').get().n,0);
});

test('cross-origin mutations and oversized payloads do not change a session',async()=>{
  const f=fixture();await f.req('PUT');
  assert.equal((await f.req('POST','message',f.receipt,payload,{Origin:'https://other.example'})).status,403);
  assert.equal((await f.req('POST','message',f.receipt,{...payload,ciphertext:'x'.repeat(48001)})).status,413);
  assert.equal(f.sqlite.prepare('SELECT receipt_hash FROM sessions').get().receipt_hash,null);
});

test('cancellation is visible to the sender and registration is rate limited',async()=>{
  const f=fixture();await f.req('PUT');await f.req('POST','message',f.receipt,payload);
  assert.equal((await f.req('DELETE')).status,200);
  assert.equal((await f.req('GET','result',f.receipt)).body.status,'cancelled');
  assert.equal((await f.req('GET','message')).body.envelope,null);
  for(let i=0;i<19;i++)await f.req('PUT');
  assert.equal((await f.req('PUT')).status,429);
});
