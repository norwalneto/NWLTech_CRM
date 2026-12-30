import test from 'node:test';
import assert from 'node:assert/strict';
import worker from './worker.mjs';
const env={NWL_MCP_OAUTH_ENABLED:'true',NWL_MCP_OAUTH_ISSUER:'https://mcp.example.invalid',CRM_OAUTH_FRONTEND_ORIGIN:'https://crm.example.invalid',CRM_OAUTH_BACKEND_ORIGIN:'http://crm.railway.internal:8080'};
const base='https://mcp.example.invalid',token='x'.repeat(43);
test('OAuth metadata and public authorization flow use fixed configured origins',async()=>{
  let r=await worker.fetch(new Request(base+'/.well-known/oauth-protected-resource/mcp'),env);
  assert.equal(r.status,200);assert.equal((await r.json()).resource,base+'/mcp');
  r=await worker.fetch(new Request(base+'/.well-known/oauth-authorization-server'),env);
  const metadata=await r.json();assert.deepEqual(metadata.code_challenge_methods_supported,['S256']);
  const p=new URLSearchParams({response_type:'code',client_id:'fake',redirect_uri:'https://example.invalid/callback',scope:'status:read',state:'state',code_challenge:'x'.repeat(43),code_challenge_method:'S256',resource:base+'/mcp'});
  r=await worker.fetch(new Request(base+'/authorize?'+p),env);
  assert.equal(r.status,303);assert.equal(new URL(r.headers.get('location')).origin,'https://crm.example.invalid');
  r=await worker.fetch(new Request(base+'/authorize?'+p+'&client_id=duplicate'),env);assert.equal(r.status,400);
});
test('OAuth mode denies anonymous and ignores old static credentials',async()=>{
  const r=await worker.fetch(new Request(base+'/mcp'),env);
  assert.equal(r.status,401);assert.match(r.headers.get('www-authenticate'),/oauth-protected-resource/);
  assert.equal((await worker.fetch(new Request(base+'/.well-known/oauth-authorization-server'),{})).status,404);
});
test('OAuth scoped route only calls dedicated upstream, never Dot or conversation',async()=>{
  const original=globalThis.fetch,calls=[];
  globalThis.fetch=async(url,opts)=>{calls.push({url,headers:opts.headers,op:JSON.parse(opts.body).operation});return Response.json(JSON.parse(opts.body).operation==='session'?{scopes:['status:read']}:{conectado:true});};
  try{
    const req=(msg)=>new Request(base+'/mcp',{method:'POST',headers:{authorization:'Bearer '+token,'content-type':'application/json'},body:JSON.stringify({jsonrpc:'2.0',id:1,...msg})});
    let r=await worker.fetch(req({method:'tools/list'}),env);
    assert.deepEqual((await r.json()).result.tools.map(x=>x.name),['status_crm']);
    r=await worker.fetch(req({method:'tools/call',params:{name:'historico_conversa',arguments:{conversa_id:'a'.repeat(36)}}}),env);assert.ok((await r.json()).error);
    r=await worker.fetch(req({method:'tools/call',params:{name:'status_crm'}}),env);assert.equal((await r.json()).result.isError,false);
    assert.equal(calls.filter(x=>x.op==='status').length,1);
    assert.ok(calls.every(x=>x.url==='http://crm.railway.internal:8080/api/mcp/oauth/resource'&&x.headers.Authorization==='Bearer '+token&&!x.headers['X-NWL-Dot-Token']));
  }finally{globalThis.fetch=original;}
});
test('token transport only forwards valid form to same private endpoint',async()=>{
  const original=globalThis.fetch;let calls=0;
  globalThis.fetch=async(url,opts)=>{calls++;assert.equal(url,'http://crm.railway.internal:8080/api/mcp/oauth/token');assert.equal(opts.redirect,'error');return Response.json({access_token:'fake'});};
  try{
    const tokenReq=(body)=>new Request(base+'/token',{method:'POST',headers:{'content-type':'application/x-www-form-urlencoded'},body});
    assert.equal((await worker.fetch(tokenReq('client_id=x&client_id=y'),env)).status,400);
    assert.equal((await worker.fetch(tokenReq('client_id=x&grant_type=authorization_code'),env)).status,200);assert.equal(calls,1);
  }finally{globalThis.fetch=original;}
});
