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

test('permission expansion advertises operations only for the consented OAuth scopes; forwards typed args',async()=>{
  const original=globalThis.fetch, calls=[];
  globalThis.fetch=async(url,opts)=>{
    const data=JSON.parse(opts.body);calls.push(data);
    return Response.json(data.operation==='session'?{scopes:['crm:read','crm:write','whatsapp:read','whatsapp:write']}:{success:true});
  };
  try{
    const call=(method,params={})=>worker.fetch(new Request(base+'/mcp',{method:'POST',headers:{authorization:'Bearer '+token,'content-type':'application/json'},body:JSON.stringify({jsonrpc:'2.0',id:2,method,params})}),env);
    const tools=(await (await call('tools/list')).json()).result.tools;
    assert.ok(tools.some(x=>x.name==='painel_crm'&&x.annotations.readOnlyHint));
    assert.ok(tools.some(x=>x.name==='atualizar_lead'&&!x.annotations.readOnlyHint));
    assert.ok(tools.some(x=>x.name==='whatsapp_responder'&&x.annotations.openWorldHint&&!x.annotations.idempotentHint));
    assert.ok(!tools.some(x=>x.name==='status_crm'));
    const ok=await (await call('tools/call',{name:'listar_leads',arguments:{limite:5,apenas_sem_site:true}})).json();
    assert.equal(ok.result.isError,false);
    assert.deepEqual(calls.at(-1),{operation:'listar_leads',arguments:{limite:5,apenas_sem_site:true}});
    for(const bad of [{limite:100},{apenas_sem_site:'true'},{empresa_id:'another'},{token:'forbidden'}]){
      const rejected=await (await call('tools/call',{name:'listar_leads',arguments:bad})).json();assert.ok(rejected.error);
    }
    assert.equal(calls.filter(x=>x.operation==='listar_leads').length,1);
  }finally{globalThis.fetch=original;}
});

test('a write error is returned as a tool error and never retried',async()=>{
  const original=globalThis.fetch,calls=[];
  globalThis.fetch=async(url,opts)=>{const data=JSON.parse(opts.body);calls.push(data.operation);return data.operation==='session'?Response.json({scopes:['whatsapp:write']}):Response.json({detail:'Envio não confirmado. Não repita.'},{status:409});};
  try{const r=await worker.fetch(new Request(base+'/mcp',{method:'POST',headers:{authorization:'Bearer '+token,'content-type':'application/json'},body:JSON.stringify({jsonrpc:'2.0',id:3,method:'tools/call',params:{name:'whatsapp_responder',arguments:{conversa_id:'10000000-0000-4000-8000-000000000001',ultimo_id:1,mensagem:'Oi'}}})}),env);
    const result=(await r.json()).result;assert.equal(result.isError,true);assert.match(result.content[0].text,/Não repita/);assert.deepEqual(calls,['session','wa_responder']);
  }finally{globalThis.fetch=original;}
});

test('single-resource compatibility never accepts another audience',async()=>{
  const p=new URLSearchParams({response_type:'code',client_id:'fake',redirect_uri:'https://example.invalid/callback',scope:'status:read',state:'state',code_challenge:'x'.repeat(43),code_challenge_method:'S256'});
  let r=await worker.fetch(new Request(base+'/authorize?'+p),env);
  assert.equal(r.status,303);assert.equal(new URL(r.headers.get('location')).searchParams.get('resource'),base+'/mcp');
  p.set('resource','https://wrong.example.invalid/mcp');
  r=await worker.fetch(new Request(base+'/authorize?'+p),env);assert.equal(r.status,400);
});

test('search only appears with the new scope; status has no external effect and search needs explicit typed arguments',async()=>{
  const original=globalThis.fetch,calls=[];
  let scopes=['status:read'];
  globalThis.fetch=async(url,opts)=>{let data=JSON.parse(opts.body);calls.push(data);return Response.json(data.operation==='session'?{scopes}:{habilitado:false});};
  try{
    const call=(method,params={})=>worker.fetch(new Request(base+'/mcp',{method:'POST',headers:{authorization:'Bearer '+token,'content-type':'application/json'},body:JSON.stringify({jsonrpc:'2.0',id:4,method,params})}),env);
    assert.deepEqual((await (await call('tools/list')).json()).result.tools.map(t=>t.name),['status_crm']);
    scopes=['status:read','buscador:execute'];
    const tools=(await (await call('tools/list')).json()).result.tools;
    assert.equal(tools.length,4);assert.ok(tools.find(t=>t.name==='buscar_empresas').annotations.openWorldHint);
    assert.ok((await (await call('tools/call',{name:'buscar_empresas',arguments:{nicho:'restaurantes',max_resultados:5}})).json()).error);
    assert.equal((await (await call('tools/call',{name:'status_buscador'})).json()).result.isError,false);
    assert.equal(calls.filter(c=>c.operation==='buscador_executar').length,0);
  }finally{globalThis.fetch=original;}
});
