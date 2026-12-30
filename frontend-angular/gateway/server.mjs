import {createServer,request as httpRequest} from 'node:http';
import {request as httpsRequest} from 'node:https';
import {createReadStream,statSync,realpathSync} from 'node:fs';
import {resolve,extname,sep} from 'node:path';
import {fileURLToPath} from 'node:url';
import {pipeline} from 'node:stream';

const WEBHOOKS=new Set(['/webhook','/api/webhook/whatsapp','/api/webhooks/whatsapp/empresas','/revisao/webhook']);
const SPA=new Set(['/','/login','/entrar','/cadastro-empresa','/recuperar','/revisao','/revisao/','/revisao/login','/revisao/cadastro','/painel','/pipeline','/clientes','/atendimento','/modelos','/tarefas','/conectar-whatsapp','/whatsapp/conectar','/ajustes','/mcp/autorizar','/inteligencia','/buscador']);
const LEGAL=new Set(['/privacidade','/exclusao-de-dados','/termos']);
const EMBED=new Set(['/conectar-whatsapp','/whatsapp/conectar']);
const HOP=new Set(['connection','keep-alive','proxy-authenticate','proxy-authorization','te','trailer','transfer-encoding','upgrade','proxy-connection']);
const SECURITY=new Set(['access-control-allow-origin','access-control-allow-credentials','access-control-allow-headers','access-control-allow-methods','access-control-expose-headers','access-control-max-age','cache-control','content-security-policy','content-security-policy-report-only','x-content-type-options','x-frame-options','referrer-policy','permissions-policy','cross-origin-opener-policy','cross-origin-resource-policy','cross-origin-embedder-policy','strict-transport-security','server','x-powered-by']);
const MIME=new Map([['.html','text/html; charset=utf-8'],['.css','text/css; charset=utf-8'],['.js','application/javascript; charset=utf-8'],['.mjs','application/javascript; charset=utf-8'],['.json','application/json; charset=utf-8'],['.ico','image/x-icon'],['.png','image/png'],['.jpeg','image/jpeg'],['.jpg','image/jpeg'],['.svg','image/svg+xml'],['.webp','image/webp'],['.woff','font/woff'],['.woff2','font/woff2'],['.txt','text/plain; charset=utf-8']]);
const STANDARD_CSP="default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; font-src 'self'; img-src 'self' data: blob:; connect-src 'self'; frame-ancestors 'none'; base-uri 'self'; form-action 'self'; object-src 'none'; worker-src 'self'";
const META_CSP="default-src 'none'; script-src 'self' https://connect.facebook.net; style-src 'self' 'unsafe-inline'; font-src 'self'; img-src 'self' data: blob: https://www.facebook.com https://staticxx.facebook.com https://connect.facebook.net; connect-src 'self' https://www.facebook.com https://web.facebook.com https://m.facebook.com https://business.facebook.com https://graph.facebook.com https://connect.facebook.net; frame-src https://www.facebook.com https://web.facebook.com https://m.facebook.com https://staticxx.facebook.com https://business.facebook.com; frame-ancestors 'none'; base-uri 'self'; form-action 'self'; object-src 'none'; worker-src 'self'";

function origin(value,name,secureOnly=false){
  let u;try{u=new URL(value)}catch{throw new Error(name+' deve conter uma origem válida.');}
  if(!(secureOnly?['https:']:['http:','https:']).includes(u.protocol)||u.username||u.password||u.pathname!=='/'||u.search||u.hash)throw new Error(name+' deve conter somente uma origem, sem credenciais, caminho, consulta ou fragmento.');
  return u;
}
export function configFromEnv(env=process.env){
  const publicOrigin=origin(env.CRM_PUBLIC_ORIGIN,'CRM_PUBLIC_ORIGIN',true),backend=origin(env.CRM_V2_BACKEND_URL??env.CRM_BACKEND_URL,'CRM_V2_BACKEND_URL (ou CRM_BACKEND_URL)');
  if(publicOrigin.hostname===backend.hostname)throw new Error('O backend interno deve ser diferente do domínio público.');
  const port=Number(env.PORT??8080);if(!Number.isInteger(port)||port<1||port>65535)throw new Error('PORT inválida.');
  const timeout=Number(env.CRM_GATEWAY_TIMEOUT_MS??120000);if(!Number.isInteger(timeout)||timeout<1000||timeout>300000)throw new Error('CRM_GATEWAY_TIMEOUT_MS inválido.');
  return {publicOrigin,backend,port,timeout,browserRoot:resolve(env.CRM_BROWSER_ROOT??fileURLToPath(new URL('../dist/frontend-angular/browser/',import.meta.url)))};
}
function harden(res,meta=false){
  res.setHeader('Cache-Control','no-store');res.setHeader('X-Content-Type-Options','nosniff');res.setHeader('Referrer-Policy','no-referrer');res.setHeader('X-Frame-Options','DENY');res.setHeader('Permissions-Policy','camera=(), microphone=(), geolocation=()');res.setHeader('Content-Security-Policy',meta?META_CSP:STANDARD_CSP);res.setHeader('Cross-Origin-Opener-Policy',meta?'same-origin-allow-popups':'same-origin');res.setHeader('Strict-Transport-Security','max-age=31536000');
}
function json(res,code,message){if(res.destroyed)return;if(res.headersSent){res.destroy();return;}res.statusCode=code;res.setHeader('Content-Type','application/json; charset=utf-8');res.end(JSON.stringify({detail:message}));}
function redirect(res,location){res.statusCode=308;res.setHeader('Location',location);res.end();}
function safePath(url){
  if(typeof url!=='string'||!url.startsWith('/')||url.startsWith('//')||url.length>16384)return null;
  const path=url.split('?',1)[0];
  if(/[\\#\x00-\x20]/.test(path)||/%(?:2f|5c|2e|00|25)/i.test(path)||path.split('/').some(p=>p==='.'||p==='..')||path.includes('//'))return null;
  try{decodeURIComponent(path)}catch{return null;}
  return path;
}
function sanitizedHeaders(req,config){
  const headers={};
  const extra=new Set(String(req.headers.connection??'').toLowerCase().split(',').map(s=>s.trim()).filter(Boolean));
  for(const [k,v] of Object.entries(req.headers)){if(v===undefined||HOP.has(k)||extra.has(k)||k==='host'||k==='authorization'||(k==='x-nwl-dot-token'&&req.url!=='/api/dot/v1')||k==='forwarded'||k.startsWith('x-forwarded-')||k==='x-real-ip'||k==='x-crm-gateway-host'||k==='x-original-url'||k==='x-rewrite-url')continue;headers[k]=v;}
  // Public origin is fixed deployment configuration, never attacker supplied. Backend is private.
  headers.host=config.publicOrigin.host;headers['x-forwarded-host']=config.publicOrigin.host;headers['x-forwarded-proto']='https';headers['x-forwarded-port']=config.publicOrigin.port||'443';headers['x-crm-gateway-host']=config.publicOrigin.host;
  return headers;
}
function readBody(req,limit){return new Promise((resolve,reject)=>{
  const declared=req.headers['content-length'];if(declared!==undefined&&(!/^\d+$/.test(declared)||Number(declared)>limit)){req.resume();return reject(Object.assign(new Error('Body too large'),{status:413}));}
  let chunks=[],size=0,done=false;req.on('data',chunk=>{if(done)return;size+=chunk.length;if(size>limit){done=true;chunks=[];reject(Object.assign(new Error('Body too large'),{status:413}));return;}chunks.push(chunk);});req.on('end',()=>{if(!done){done=true;resolve(Buffer.concat(chunks,size));}});req.on('aborted',()=>{if(!done){done=true;reject(Object.assign(new Error('Aborted'),{status:400}));}});req.on('error',err=>{if(!done){done=true;reject(err)}});
});}
function requestBackend(config,options,callback){const b=config.backend;const requester=b.protocol==='https:'?httpsRequest:httpRequest;return requester({protocol:b.protocol,hostname:b.hostname.startsWith('[')?b.hostname.slice(1,-1):b.hostname,port:b.port||undefined,...options},callback);}
function cleanResponseHeaders(up,res,config){
  const extra=new Set(String(up.headers.connection??'').toLowerCase().split(',').map(x=>x.trim()).filter(Boolean));
  for(const [k,v] of Object.entries(up.headers)){
    if(v===undefined||HOP.has(k)||extra.has(k)||SECURITY.has(k))continue;
    if(k==='location'){
      let u;try{u=new URL(v,config.publicOrigin)}catch{return false;}
      if(u.origin!==config.publicOrigin.origin||!['http:','https:'].includes(u.protocol))return false;
      res.setHeader('Location',u.pathname+u.search+u.hash);continue;
    }
    // Preserve each Set-Cookie field separately, including SameSite/HttpOnly/Secure.
    res.setHeader(k,v);
  }
  return true;
}
async function proxy(req,res,config,path,isWebhook){
  const limit=isWebhook?3*1024*1024:path==='/api/empresa/logo'?512*1024:256*1024;
  let body;try{body=await readBody(req,limit);}catch(err){return json(res,err.status??400,err.status===413?'Corpo da requisição excede o limite.':'Requisição inválida.');}
  if(res.destroyed)return;
  const headers=sanitizedHeaders(req,config);delete headers['content-length'];if(body.length||req.headers['content-length']!==undefined||req.headers['transfer-encoding']!==undefined)headers['content-length']=String(body.length);
  const upstream=requestBackend(config,{method:req.method,path:req.url,headers},up=>{
    if(!cleanResponseHeaders(up,res,config)){up.resume();for(const k of res.getHeaderNames())res.removeHeader(k);harden(res);return json(res,502,'Resposta inválida do backend.');}
    res.statusCode=up.statusCode??502;pipeline(up,res,()=>{});
  });
  upstream.setTimeout(config.timeout,()=>upstream.destroy(new Error('timeout')));upstream.on('error',()=>json(res,502,'Backend indisponível.'));res.on('close',()=>{if(!res.writableEnded)upstream.destroy();});upstream.end(body);
}
function readiness(req,res,config){
  const upstream=requestBackend(config,{method:'GET',path:'/readyz',headers:{host:config.publicOrigin.host,'x-forwarded-host':config.publicOrigin.host,'x-forwarded-proto':'https','x-forwarded-port':config.publicOrigin.port||'443'}},up=>{up.resume();up.on('end',()=>{if(res.destroyed)return;const ok=up.statusCode>=200&&up.statusCode<300;res.statusCode=ok?200:503;res.setHeader('Content-Type','application/json; charset=utf-8');res.end(JSON.stringify({status:ok?'pronto':'indisponivel'}));});});upstream.setTimeout(5000,()=>upstream.destroy(new Error('timeout')));upstream.on('error',()=>json(res,503,'Backend indisponível.'));res.on('close',()=>{if(!res.writableEnded)upstream.destroy();});upstream.end();
}
function file(req,res,root,name){
  let target;try{target=realpathSync(resolve(root,name));if(!target.startsWith(root+sep))throw Error();const stat=statSync(target);if(!stat.isFile())throw Error();res.setHeader('Content-Length',stat.size);}catch{return json(res,404,'Página não encontrada.');}
  res.setHeader('Content-Type',MIME.get(extname(target))??'application/octet-stream');if(req.method==='HEAD')return res.end();pipeline(createReadStream(target),res,()=>{});
}
export function createGateway(config){
  const root=realpathSync(config.browserRoot);if(!statSync(resolve(root,'index.csr.html')).isFile())throw new Error('Build browser ausente. Execute npm run build.');
  const server=createServer(async(req,res)=>{
    try{harden(res);const path=safePath(req.url);if(!path)return json(res,400,'Requisição inválida.');
    if(path==='/healthz'){if(req.method!=='GET'&&req.method!=='HEAD')return json(res,405,'Método não permitido.');return readiness(req,res,config);}
    // Railway's health probe may use another internal Host; no other public routes allow it.
    if(String(req.headers.host??'').toLowerCase()!==config.publicOrigin.host.toLowerCase())return json(res,421,'Host não permitido.');
    if(WEBHOOKS.has(path)){if(!['GET','POST'].includes(req.method))return json(res,405,'Método não permitido.');return proxy(req,res,config,path,true);}
    // OAuth token/resource are reachable only from the private MCP transport, never via this public gateway.
    if(path.startsWith('/api/mcp/oauth/'))return json(res,404,'Página não encontrada.');
    if(path.startsWith('/api/')||path.startsWith('/revisao/api/')){
      if(req.headers.origin!==undefined&&req.headers.origin!==config.publicOrigin.origin)return json(res,403,'Origem não permitida.');
      if(String(req.headers['sec-fetch-site']??'').toLowerCase()==='cross-site'&&!['GET','HEAD','OPTIONS'].includes(req.method))return json(res,403,'Origem não permitida.');
      return proxy(req,res,config,path,false);
    }
    if(req.method!=='GET'&&req.method!=='HEAD')return json(res,405,'Método não permitido.');
    const query=req.url.slice(path.length);
    if(path==='/index.html')return redirect(res,'/'+query);
    if(path==='/revisao')return redirect(res,'/revisao/'+query);
    if(path.endsWith('/')&&LEGAL.has(path.slice(0,-1)))return redirect(res,path.slice(0,-1)+query);
    if(LEGAL.has(path))return file(req,res,root,path.slice(1)+'.html');
    if(SPA.has(path)){harden(res,EMBED.has(path));return file(req,res,root,'index.csr.html');}
    if(path==='/css/legal.css'||path==='/favicon.ico'||/^\/(?:[A-Za-z0-9_-]+\.(?:js|mjs|css|woff2?|png|jpe?g|webp|svg)|(?:assets|media)\/[A-Za-z0-9_./-]+\.(?:png|jpe?g|webp|svg|woff2?|ico))$/.test(path))return file(req,res,root,path.slice(1));
    return json(res,404,'Página não encontrada.');
    }catch{json(res,502,'Não foi possível processar a requisição.');}
  });
  server.requestTimeout=60000;server.headersTimeout=15000;server.keepAliveTimeout=5000;return server;
}
if(process.argv[1]&&resolve(process.argv[1])===fileURLToPath(import.meta.url)){
  const cfg=configFromEnv();const server=createGateway(cfg);server.listen(cfg.port,'::',()=>console.log('CRM gateway pronto para receber conexões.'));
  const stop=()=>{server.close(()=>process.exit(0));setTimeout(()=>process.exit(1),10000).unref();};process.on('SIGTERM',stop);process.on('SIGINT',stop);
}
