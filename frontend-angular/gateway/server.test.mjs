import {test,before,after} from 'node:test';
import assert from 'node:assert/strict';
import {createServer,request} from 'node:http';
import {createHmac} from 'node:crypto';
import {mkdtempSync,writeFileSync,mkdirSync,rmSync,readFileSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {configFromEnv,createGateway} from './server.mjs';
const PUBLIC='https://crm.example.invalid';
const HOST='crm.example.invalid';
const secret='fixture-secret-not-production';
const raw=Buffer.from('{\n  "nome": "ação ✓",\n  "value": 12.0\n}\n');
const signed='sha256='+createHmac('sha256',secret).update(raw).digest('hex');
const root=mkdtempSync(join(tmpdir(),'crm-gateway-'));
let backend,gateway,port,backendPort,last,ready=true;
const cookies=['crm=fixture; Path=/; HttpOnly; Secure; SameSite=Lax','XSRF-TOKEN=fixture; Path=/; Secure; SameSite=Lax'];
function listen(s){return new Promise(resolve=>s.listen(0,'127.0.0.1',()=>resolve(s.address().port)));}
function stop(s){return new Promise(resolve=>s.close(resolve));}
function call(path,{method='GET',headers={},body}={}){return new Promise((resolve,reject)=>{const req=request({hostname:'127.0.0.1',port,path,method,headers:{host:HOST,...headers}},res=>{const parts=[];res.on('data',b=>parts.push(b));res.on('end',()=>resolve({status:res.statusCode,headers:res.headers,body:Buffer.concat(parts)}));});req.on('error',reject);req.end(body);});}
before(async()=>{
 for(const [name,content] of Object.entries({'index.csr.html':'<!doctype html><base href="/"><script type="module" src="main-TEST.js"></script>','main-TEST.js':'console.log("fixture")','favicon.ico':'ICO','privacidade.html':'privacidade','termos.html':'termos','exclusao-de-dados.html':'exclusao-de-dados'}))writeFileSync(join(root,name),content);
 mkdirSync(join(root,'css'));writeFileSync(join(root,'css','legal.css'),'body{color:white}');
 backend=createServer(async(req,res)=>{const chunks=[];for await(const c of req)chunks.push(c);const body=Buffer.concat(chunks);last={url:req.url,method:req.method,headers:req.headers,body};
   if(req.url==='/readyz'){res.statusCode=ready?200:503;return res.end(ready?'fixture ready':'private error detail');}
   if(req.url.startsWith('/api/redirect')){res.statusCode=302;res.setHeader('Location','https://outside.example.invalid/');return res.end();}
   if(req.url.startsWith('/webhook')||req.url.startsWith('/revisao/webhook')||req.url.startsWith('/api/webhook')){
     if(req.method==='GET')return res.end('challenge-fixture');
     const h='sha256='+createHmac('sha256',secret).update(body).digest('hex');res.statusCode=h===req.headers['x-hub-signature-256']?200:403;return res.end('signed fixture');
   }
   if(req.url.startsWith('/api/unknown')){res.statusCode=404;return res.end('backend 404');}
   res.setHeader('Set-Cookie',cookies);res.setHeader('Access-Control-Allow-Origin','*');res.setHeader('Cache-Control','public,max-age=100');res.setHeader('Content-Type','application/json');res.end(JSON.stringify({fixture:true}));
 });backendPort=await listen(backend);
 gateway=createGateway({...configFromEnv({CRM_PUBLIC_ORIGIN:PUBLIC,CRM_BACKEND_URL:`http://127.0.0.1:${backendPort}`,CRM_GATEWAY_TIMEOUT_MS:'2000',PORT:'8080',CRM_BROWSER_ROOT:root})});port=await listen(gateway);
});
after(async()=>{await stop(gateway);await stop(backend);rmSync(root,{recursive:true,force:true});});
test('origin configuration rejects malformed, path, credentials and public loop',()=>{
 for(const v of ['http://crm.example.invalid','https://user:pass@crm.example.invalid','https://crm.example.invalid/path','https://crm.example.invalid?x=y'])assert.throws(()=>configFromEnv({CRM_PUBLIC_ORIGIN:v,CRM_BACKEND_URL:'http://127.0.0.1:8082'}));
 assert.throws(()=>configFromEnv({CRM_PUBLIC_ORIGIN:PUBLIC,CRM_BACKEND_URL:PUBLIC}));
});
test('API request keeps cookies, CSRF and Origin; trusted forwarding overwrites spoofed values',async()=>{
 const r=await call('/api/leads?foo=one%20two',{method:'PATCH',headers:{origin:PUBLIC,'x-xsrf-token':'fixture','cookie':'crm=fixture; XSRF-TOKEN=fixture','content-type':'application/json','forwarded':'host=evil.invalid;proto=http','x-forwarded-host':'evil.invalid','x-forwarded-proto':'http','x-forwarded-port':'999','x-forwarded-for':'1.2.3.4','x-crm-gateway-host':'evil.invalid','authorization':'Bearer never-forward-this'},body:raw});
 assert.equal(r.status,200);assert.equal(last.url,'/api/leads?foo=one%20two');assert.deepEqual(last.body,raw);assert.equal(last.headers.origin,PUBLIC);assert.equal(last.headers.cookie,'crm=fixture; XSRF-TOKEN=fixture');assert.equal(last.headers['x-xsrf-token'],'fixture');assert.equal(last.headers.host,HOST);assert.equal(last.headers['x-forwarded-host'],HOST);assert.equal(last.headers['x-forwarded-proto'],'https');assert.equal(last.headers['x-forwarded-port'],'443');assert.equal(last.headers['x-crm-gateway-host'],HOST);assert.equal(last.headers.forwarded,undefined);assert.equal(last.headers['x-forwarded-for'],undefined);assert.equal(last.headers.authorization,undefined);assert.deepEqual(r.headers['set-cookie'],cookies);assert.equal(r.headers['access-control-allow-origin'],undefined);assert.equal(r.headers['cache-control'],'no-store');
});
test('all four legacy webhook URLs keep raw signed UTF8 bytes, challenge and query; no cookie/CSRF requirement',async()=>{
 for(const p of ['/webhook','/api/webhook/whatsapp','/api/webhooks/whatsapp/empresas','/revisao/webhook']){
   const r=await call(p+'?hub.mode=subscribe&hub.verify_token=foo%2Bbar&hub.challenge=123');assert.equal(r.status,200);assert.equal(r.body.toString(),'challenge-fixture');assert.equal(last.url,p+'?hub.mode=subscribe&hub.verify_token=foo%2Bbar&hub.challenge=123');
   const post=await call(p,{method:'POST',headers:{'Content-Type':'application/json','X-Hub-Signature-256':signed},body:raw});assert.equal(post.status,200);assert.deepEqual(last.body,raw);assert.equal(last.headers['x-hub-signature-256'],signed);assert.equal(last.headers.cookie,undefined);assert.equal(last.headers['x-xsrf-token'],undefined);
   const bad=await call(p,{method:'POST',headers:{'X-Hub-Signature-256':signed},body:Buffer.concat([raw,Buffer.from(' ')] )});assert.equal(bad.status,403);
 }
});
test('API review namespace and unknown API are forwarded, not rendered as SPA',async()=>{assert.equal((await call('/revisao/api/auth/sessao')).status,200);assert.equal(last.url,'/revisao/api/auth/sessao');const r=await call('/api/unknown');assert.equal(r.status,404);assert.equal(r.body.toString(),'backend 404');assert.equal((await call('/revisao/webhook/not-real')).status,404);});
test('spoofed host/origin, unsafe URL and cross-site mutation cannot pass upstream',async()=>{
 const orig=last;
 assert.equal((await call('/api/leads',{headers:{host:'attacker.invalid'}})).status,421);
 assert.equal((await call('/api/leads',{method:'POST',headers:{origin:'https://attacker.invalid'}})).status,403);
 assert.equal((await call('/api/leads',{method:'POST',headers:{'sec-fetch-site':'cross-site'}})).status,403);
 assert.equal((await call('//attacker.invalid/api/leads')).status,400);
 assert.equal((await call('/api/%2e%2e/webhook')).status,400);
 assert.equal((await call('/api/foo/%2Fbar')).status,400);assert.equal(last,orig);
 assert.equal((await call('/api/redirect')).status,502);
});
test('legal pages, old paths and CSR routes serve exactly the intended assets/redirects, CSP allows blobs but SDK only on embed',async()=>{
 for(const p of ['/privacidade','/exclusao-de-dados','/termos']){const r=await call(p);assert.equal(r.status,200);assert.equal(r.body.toString(),p.slice(1));assert.equal((await call(p+'/')).headers.location,p);}
 assert.equal((await call('/css/legal.css')).status,200);assert.equal((await call('/main-TEST.js')).status,200);assert.equal((await call('/index.html')).headers.location,'/');assert.equal((await call('/revisao')).headers.location,'/revisao/');
 for(const p of ['/','/login','/entrar','/cadastro-empresa','/revisao/','/revisao/login','/revisao/cadastro','/painel','/pipeline','/clientes','/atendimento','/modelos','/tarefas','/ajustes','/inteligencia','/buscador']){const r=await call(p);assert.equal(r.status,200);assert.match(r.body.toString(),/<base href="\/">/);assert.match(r.headers['content-security-policy'],/blob:/);assert.doesNotMatch(r.headers['content-security-policy'],/connect\.facebook\.net/);}
 for(const p of ['/whatsapp/conectar','/conectar-whatsapp']){const r=await call(p);assert.equal(r.status,200);assert.match(r.headers['content-security-policy'],/connect\.facebook\.net/);assert.equal(r.headers['cross-origin-opener-policy'],'same-origin-allow-popups');}
 assert.equal((await call('/not-a-route')).status,404);assert.equal((await call('/.env')).status,404);assert.equal((await call('/index.csr.html')).status,404);
});
test('readiness proxies only readiness status, no private details; upload limits differ',async()=>{
 let r=await call('/healthz',{headers:{host:'railway-health.internal'}});assert.equal(r.status,200);assert.equal(last.url,'/readyz');assert.equal(r.body.toString(),'{"status":"pronto"}');ready=false;r=await call('/healthz');assert.equal(r.status,503);assert.equal(r.body.toString(),'{"status":"indisponivel"}');ready=true;
 r=await call('/api/empresa/logo',{method:'POST',headers:{origin:PUBLIC,'content-type':'application/octet-stream','x-crm-logo-mime':'image/png'},body:Buffer.alloc(512*1024)});assert.equal(r.status,200);assert.equal(last.body.length,512*1024);assert.equal(last.headers['x-crm-logo-mime'],'image/png');
 r=await call('/api/empresa/logo',{method:'POST',body:Buffer.alloc(512*1024+1)});assert.equal(r.status,413);
 r=await call('/api/ia/materiais',{method:'POST',body:Buffer.alloc(256*1024+1)});assert.equal(r.status,413);
 r=await call('/webhook',{method:'POST',body:Buffer.alloc(3*1024*1024+1)});assert.equal(r.status,413);
});

test('Dot credential only forwarded to its exact endpoint',async()=>{
 await call('/api/dot/v1',{method:'POST',headers:{'x-nwl-dot-token':'fixture','content-type':'application/json'},body:Buffer.from('{"operacao":"status"}')});
 assert.equal(last.headers['x-nwl-dot-token'],'fixture');
 await call('/api/leads',{headers:{'x-nwl-dot-token':'fixture'}});
 assert.equal(last.headers['x-nwl-dot-token'],undefined);
});

test('OAuth private transport routes blocked by public CRM gateway',async()=>{assert.equal((await call('/api/mcp/oauth/token')).status,404);assert.equal((await call('/api/mcp/oauth/resource')).status,404);assert.equal((await call('/mcp/autorizar')).status,200);});
