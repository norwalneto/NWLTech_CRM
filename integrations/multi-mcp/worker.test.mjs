import test from 'node:test';
import assert from 'node:assert/strict';
import {createHash,randomBytes} from 'node:crypto';
import worker from './worker.mjs';
const token=randomBytes(32).toString('base64url'), other=randomBytes(32).toString('base64url');
const hash=x=>createHash('sha256').update(x).digest('hex');
const future=Math.floor(Date.now()/1000)+3600;
const clients=[{name:'claude',active:true,token_sha256:hash(token),scopes:['status:read','profile:read'],expires_epoch:future},{name:'gemini',active:true,token_sha256:hash(other),scopes:['status:read','conversation:read'],expires_epoch:future}];
const env={NWL_MULTI_MCP_ENABLED:'true',NWL_MCP_CLIENTS:JSON.stringify(clients),CRM_DOT_TOKEN:'z'.repeat(43),CRM_ORIGIN:'https://crm.example.invalid'};
function request(method,params={},opts={}){
 const {key=token,cfg=env,extra={},id=1,http='POST'}=opts;
 return worker.fetch(new Request('https://remote.example.invalid/mcp',{method:http,headers:{'Content-Type':'application/json',...(key?{Authorization:'Bearer '+key}:{}),...extra},...(http==='POST'?{body:JSON.stringify({jsonrpc:'2.0',id,method,params})}:{})}),cfg);
}
test('default deny: no token, wrong token, spoofed owner header, disabled integration',async()=>{
 for (const opts of [{key:null},{key:'x'.repeat(43)},{key:null,extra:{'oai-authenticated-user-email':'owner@example.invalid'}},{cfg:{...env,NWL_MULTI_MCP_ENABLED:'false'}}])assert.equal((await request('tools/list',{},opts)).status,401);
});
test('expiry, revocation, duplicated identity and invalid scope fail closed',async()=>{
 for(const c of [[{...clients[0],expires_epoch:1}],[{...clients[0],active:false}],[clients[0],clients[0]],[{...clients[0],scopes:['send']}]]){
  assert.equal((await request('tools/list',{},{cfg:{...env,NWL_MCP_CLIENTS:JSON.stringify(c)}})).status,401);
 }
});
test('negotiates legacy Streamable HTTP versions and read-only scopes',async()=>{
 const init=await (await request('initialize',{protocolVersion:'2025-06-18'})).json();
 assert.equal(init.result.protocolVersion,'2025-06-18');
 const a=await(await request('tools/list')).json(), b=await(await request('tools/list',{},{key:other})).json();
 assert.deepEqual(a.result.tools.map(t=>t.name),['status_crm','contexto_empresa']);
 assert.deepEqual(b.result.tools.map(t=>t.name),['status_crm','mensagens_pendentes','historico_conversa']);
 assert.ok([...a.result.tools,...b.result.tools].every(t=>t.annotations.readOnlyHint));
 assert.equal((await request('ping',{},{http:'GET'})).status,405);
 assert.equal((await request('ping',{},{extra:{Origin:'https://evil.invalid'}})).status,403);
});
test('blocked writes, tenant override and cross-scope reads never call CRM',async()=>{
 const orig=fetch;let calls=0;globalThis.fetch=async()=>{calls++;throw Error()};
 try{
  for(const p of [{name:'responder_conversa'},{name:'encaminhar_humano'},{name:'retomar_conversa'},{name:'historico_conversa',arguments:{conversa_id:'11111111-1111-1111-1111-111111111111'}},{name:'status_crm',arguments:{company_id:'other'}},{name:'__proto__'}])assert.equal((await(await request('tools/call',p)).json()).error.code,-32602);
  assert.equal(calls,0);
 }finally{globalThis.fetch=orig;}
});
test('successful scoped read calls only fixed upstream endpoint, credentials not echoed',async()=>{
 const orig=fetch;let calls=0;globalThis.fetch=async(url,opts)=>{
  calls++;assert.equal(String(url),'https://crm.example.invalid/api/dot/v1');assert.equal(opts.headers['X-NWL-Dot-Token'],env.CRM_DOT_TOKEN);assert.equal(opts.redirect,'error');
  assert.deepEqual(JSON.parse(opts.body),{operacao:'status'});return Response.json({conectado:true,envio_dot_habilitado:true});
 };
 try{const r=await(await request('tools/call',{name:'status_crm'})).json();const out=JSON.parse(r.result.content[0].text);assert.equal(out.conectado,true);assert.equal(out.envio_dot_habilitado,false);assert.equal(calls,1);assert.ok(!JSON.stringify(r).includes(env.CRM_DOT_TOKEN));}finally{globalThis.fetch=orig;}
});
test('notification cannot trigger upstream; invalid arguments/response errors fail safe',async()=>{
 const orig=fetch;let calls=0;globalThis.fetch=async()=>{calls++;return new Response('error',{status:503});};
 try{
  const n=await worker.fetch(new Request('https://remote.example.invalid/mcp',{method:'POST',headers:{'Content-Type':'application/json',Authorization:'Bearer '+token},body:JSON.stringify({jsonrpc:'2.0',method:'tools/call',params:{name:'status_crm'}})}),env);
  assert.equal(n.status,202);assert.equal(calls,0);
  const r=await(await request('tools/call',{name:'status_crm'})).json();assert.equal(r.result.isError,true);
 }finally{globalThis.fetch=orig;}
});
