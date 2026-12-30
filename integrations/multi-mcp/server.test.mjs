import test from 'node:test';
import assert from 'node:assert/strict';
import {once} from 'node:events';
import {randomBytes,createHash} from 'node:crypto';
import {createServer} from './server.mjs';
const token=randomBytes(32).toString('base64url');
async function run(env,fn){
  const s=createServer(env);
  s.listen(0,'127.0.0.1');await once(s,'listening');
  try{await fn('http://127.0.0.1:'+s.address().port);}
  finally{await new Promise((resolve,reject)=>s.close(e=>e?reject(e):resolve()));}
}
test('Railway HTTP entrypoint is healthy but MCP is disabled by default', async()=>{
 await run({},async base=>{
  const h=await fetch(base+'/health');assert.equal(h.status,200);assert.equal((await h.json()).status,'ok');
  const r=await fetch(base+'/mcp',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({jsonrpc:'2.0',id:1,method:'tools/list'})});
  assert.equal(r.status,401);
 });
});
test('HTTP entrypoint negotiates tools for authenticated read-only client',async()=>{
 const env={NWL_MULTI_MCP_ENABLED:'true',NWL_MCP_CLIENTS:JSON.stringify([{active:true,token_sha256:createHash('sha256').update(token).digest('hex'),scopes:['status:read'],expires_epoch:Math.floor(Date.now()/1000)+60}])};
 await run(env,async base=>{
  const r=await fetch(base+'/mcp',{method:'POST',headers:{'Content-Type':'application/json',Authorization:'Bearer '+token},body:JSON.stringify({jsonrpc:'2.0',id:1,method:'tools/list'})});
  assert.equal(r.status,200);assert.deepEqual((await r.json()).result.tools.map(t=>t.name),['status_crm']);
 });
});
