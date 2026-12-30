import http from 'node:http';
import {Readable} from 'node:stream';
import {pathToFileURL} from 'node:url';
import worker from './worker.mjs';

export function createServer(env=process.env){
  const server=http.createServer({maxHeaderSize:8192,requestTimeout:30000,headersTimeout:10000},async (incoming,outgoing)=>{
    try{
      // Fixed synthetic origin: never trust Host or forwarded Host headers for routing.
      const url=new URL(incoming.url,'http://mcp.local');
      if(url.origin!=='http://mcp.local'){outgoing.writeHead(400);return outgoing.end();}
      if(incoming.method==='GET'&&url.pathname==='/health'){
        outgoing.writeHead(200,{'Content-Type':'application/json','Cache-Control':'no-store'});
        return outgoing.end(JSON.stringify({status:'ok',service:'nwltech-multi-mcp'}));
      }
      const headers=new Headers();
      for(const [key,val] of Object.entries(incoming.headers)){if(typeof val==='string')headers.set(key,val);else if(Array.isArray(val))for(const item of val)headers.append(key,item);}
      const method=incoming.method??'GET';
      const options={method,headers};
      if(method!=='GET'&&method!=='HEAD'){options.body=Readable.toWeb(incoming);options.duplex='half';}
      const response=await worker.fetch(new Request(url,options),env);
      outgoing.writeHead(response.status,Object.fromEntries(response.headers));
      if(response.body)Readable.fromWeb(response.body).pipe(outgoing);else outgoing.end();
    }catch{
      if(!outgoing.headersSent)outgoing.writeHead(500,{'Cache-Control':'no-store'});
      outgoing.end();
    }
  });
  return server;
}
if(process.argv[1]&&import.meta.url===pathToFileURL(process.argv[1]).href){
  const port=Number(process.env.PORT??8080);
  if(!Number.isInteger(port)||port<1||port>65535)throw Error('PORT inválida');
  createServer().listen(port,'0.0.0.0',()=>console.log('NWL Tech MCP pronto; acesso externo exige configuração explícita.'));
}
