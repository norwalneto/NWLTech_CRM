// The CRM owns clients, tenant-bound grants, consent and tokens. This edge is only an OAuth/MCP transport.
const NO_STORE={'Cache-Control':'no-store','Pragma':'no-cache','X-Content-Type-Options':'nosniff','Referrer-Policy':'no-referrer'};
const JSON_HEADERS={...NO_STORE,'Content-Type':'application/json'};
const SCOPES=['status:read','profile:read'];
const json=(value,status=200)=>new Response(JSON.stringify(value),{status,headers:JSON_HEADERS});
export const oauthOn=env=>env.NWL_MCP_OAUTH_ENABLED==='true';
function secureOrigin(value){
  const u=new URL(value);
  if(u.protocol!=='https:'||u.username||u.password||u.pathname!=='/'||u.search||u.hash)throw Error('Invalid configured HTTPS origin');
  return u.origin;
}
function backend(env){
  const u=new URL(env.CRM_OAUTH_BACKEND_ORIGIN);
  if(u.username||u.password||u.pathname!=='/'||u.search||u.hash||
     !(u.protocol==='https:'||u.protocol==='http:'&&u.hostname.endsWith('.railway.internal')))throw Error('Invalid configured private backend');
  return u.origin;
}
export function issuer(env){return secureOrigin(env.NWL_MCP_OAUTH_ISSUER);}
export function oauthChallenge(env){
  try{return 'Bearer resource_metadata="'+issuer(env)+'/.well-known/oauth-protected-resource/mcp"';}catch{return 'Bearer realm="NWL CRM"';}
}
async function bounded(req,limit){
  if(Number(req.headers.get('content-length'))>limit)throw Error();
  let size=0;const reader=req.body?.getReader();if(!reader)throw Error();const chunks=[];
  try{while(true){const {done,value}=await reader.read();if(done)break;size+=value.byteLength;if(size>limit){await reader.cancel();throw Error();}chunks.push(value);}}
  finally{reader.releaseLock();}
  const result=new Uint8Array(size);let offset=0;for(const chunk of chunks){result.set(chunk,offset);offset+=chunk.length;}
  return new TextDecoder('utf-8',{fatal:true}).decode(result);
}
function limited(params,allowed){
  const keys=[...params.keys()];
  return keys.length<=allowed.length&&new Set(keys).size===keys.length&&keys.every(x=>allowed.includes(x));
}
export async function oauthRoutes(req,env){
  const url=new URL(req.url),path=url.pathname;
  if(!['/.well-known/oauth-protected-resource/mcp','/.well-known/oauth-protected-resource','/.well-known/oauth-authorization-server','/authorize','/token'].includes(path))return null;
  if(!oauthOn(env))return json({error:'not_available'},404);
  let iss;try{iss=issuer(env);}catch{return json({error:'temporarily_unavailable'},503);}
  if(path.startsWith('/.well-known/')){
    if(req.method!=='GET')return json({error:'invalid_request'},405);
    if(path.includes('protected-resource'))return json({resource:iss+'/mcp',authorization_servers:[iss],scopes_supported:SCOPES,bearer_methods_supported:['header'],resource_name:'NWL Tech CRM'});
    return json({issuer:iss,authorization_endpoint:iss+'/authorize',token_endpoint:iss+'/token',response_types_supported:['code'],grant_types_supported:['authorization_code','refresh_token'],code_challenge_methods_supported:['S256'],token_endpoint_auth_methods_supported:['none'],scopes_supported:SCOPES,response_modes_supported:['query']});
  }
  if(path==='/authorize'){
    const fields=['response_type','client_id','redirect_uri','scope','state','code_challenge','code_challenge_method','resource'];
    if(req.method!=='GET'||url.search.length>5000||!limited(url.searchParams,fields)||!fields.every(k=>url.searchParams.has(k)))return json({error:'invalid_request'},400);
    try{const target=new URL('/mcp/autorizar',secureOrigin(env.CRM_OAUTH_FRONTEND_ORIGIN));target.search=url.search;return new Response(null,{status:303,headers:{...NO_STORE,Location:target.href}});}catch{return json({error:'temporarily_unavailable'},503);}
  }
  if(req.method!=='POST'||!(req.headers.get('content-type')??'').startsWith('application/x-www-form-urlencoded')||req.headers.has('authorization'))return json({error:'invalid_request'},400);
  let body;
  try{body=await bounded(req,12000);const p=new URLSearchParams(body);if(!limited(p,['grant_type','client_id','code','redirect_uri','code_verifier','resource','refresh_token','scope']))throw Error();}catch{return json({error:'invalid_request'},400);}
  try{
    const upstream=await fetch(backend(env)+'/api/mcp/oauth/token',{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},body,redirect:'error',signal:AbortSignal.timeout(15000)});
    if(upstream.status!==200&&upstream.status!==400&&upstream.status!==503)return json({error:'temporarily_unavailable'},503);
    return json(await upstream.json(),upstream.status);
  }catch{return json({error:'temporarily_unavailable'},503);}
}
export async function oauthResource(env,token,operation){
  if(!/^[A-Za-z0-9_-]{43}$/.test(token??''))return null;
  const response=await fetch(backend(env)+'/api/mcp/oauth/resource',{method:'POST',headers:{'Content-Type':'application/json','Authorization':'Bearer '+token},body:JSON.stringify({operation}),redirect:'error',signal:AbortSignal.timeout(15000)});
  if(!response.ok)return null;
  return await response.json();
}
