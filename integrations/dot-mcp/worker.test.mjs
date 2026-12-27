import test from 'node:test';
import assert from 'node:assert/strict';
import worker from './worker.mjs';
const ledger=new Map();
const DB={prepare(sql){return {bind(...args){return {async run(){const k=args.slice(sql.startsWith('UPDATE')?1:0,sql.startsWith('UPDATE')?3:2).join(':');if(sql.startsWith('INSERT')){if(ledger.has(k))return {meta:{changes:0}};ledger.set(k,'RESERVED');return {meta:{changes:1}};}ledger.set(k,args[0]);return {meta:{changes:1}};},async first(){const v=ledger.get(args.join(':'));return v?{status:v}:null;}}}}}};
const env={DB,NWL_OWNER_EMAIL:'owner@example.invalid', CRM_DOT_TOKEN:'z'.repeat(43), CRM_ORIGIN:'https://crm.example.invalid'};
function call(method,params={},email='owner@example.invalid',cfg=env){
 return worker.fetch(new Request('https://site.example.invalid/mcp',{method:'POST',headers:{'Content-Type':'application/json','oai-authenticated-user-email':email},body:JSON.stringify({jsonrpc:'2.0',id:1,method,params})}),cfg).then(r=>r.json());
}
test('discovery lists 6 narrow tools with read/write annotations',async()=>{
 const r=await call('tools/list');assert.equal(r.result.tools.length,6);assert.equal(r.result.tools.filter(t=>t.annotations.readOnlyHint).length,3);
});
test('other identity rejected; no upstream call',async()=>{
 const r=await call('tools/call',{name:'status_crm'},'other@example.invalid');assert.equal(r.result.isError,true);
});
test('unknown op and tenant override rejected',async()=>{
 assert.equal((await call('tools/call',{name:'__proto__'})).error.code,-32602);
 assert.equal((await call('tools/call',{name:'status_crm',arguments:{company_id:'other'}})).error.code,-32602);
});
test('credentials not exposed and exact operation sent to fixed endpoint',async()=>{
 const orig=globalThis.fetch;globalThis.fetch=async(url,options)=>{
  assert.equal(String(url),'https://crm.example.invalid/api/dot/v1');
  assert.equal(options.headers['X-NWL-Dot-Token'],env.CRM_DOT_TOKEN);
  assert.deepEqual(JSON.parse(options.body),{operacao:'status'});
  assert.equal(options.redirect,'error');
  return Response.json({conectado:true,envio_dot_habilitado:false});
 };
 try{const r=await call('tools/call',{name:'status_crm'});assert.equal(r.result.isError,false);assert.ok(!JSON.stringify(r).includes(env.CRM_DOT_TOKEN));}finally{globalThis.fetch=orig;}
});
test('mutations require expected message; transport error says do not repeat',async()=>{
 assert.equal((await call('tools/call',{name:'responder_conversa',arguments:{conversa_id:'a'.repeat(36),texto:'Olá'}})).error.code,-32602);
 const orig=globalThis.fetch;globalThis.fetch=async()=>{throw Error('network')};
 try{const r=await call('tools/call',{name:'responder_conversa',arguments:{conversa_id:'a'.repeat(36),mensagem_id:1,texto:'Olá'}});
 assert.equal(r.result.isError,true);assert.equal(JSON.parse(r.result.content[0].text).nao_repetir,true);}finally{globalThis.fetch=orig;}
});

test('durable reservation prevents duplicate even if previous network outcome uncertain',async()=>{
 let calls=0;const orig=globalThis.fetch;globalThis.fetch=async()=>{calls++;throw Error('uncertain')};
 const args={conversa_id:'b'.repeat(36),mensagem_id:2,texto:'Olá'};
 try{
  const first=await call('tools/call',{name:'responder_conversa',arguments:args});
  assert.equal(first.result.isError,true);assert.equal(ledger.get(args.conversa_id+':2'),'REVIEW');
  const again=await call('tools/call',{name:'responder_conversa',arguments:args});
  assert.equal(again.result.isError,true);assert.equal(calls,1);
 }finally{globalThis.fetch=orig;}
});
