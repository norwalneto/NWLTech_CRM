import {TestBed} from '@angular/core/testing';
import {describe,expect,it,vi} from 'vitest';
import {Api} from '../core/api';
import {McpInboundPage} from './mcp-inbound';
describe('Integrações MCP de entrada',()=>{
  it('mostra o cadastro, restrições e endpoint, sem conceder acesso automaticamente',async()=>{
    const api={get:vi.fn(async()=>({enabled:true,endpoint:'https://mcp.example.invalid/mcp',clients:[]})),post:vi.fn()};
    await TestBed.configureTestingModule({imports:[McpInboundPage],providers:[{provide:Api,useValue:api}]}).compileComponents();
    const f=TestBed.createComponent(McpInboundPage);f.detectChanges();await f.whenStable();f.detectChanges();
    const root:HTMLElement=f.nativeElement;
    expect(root.textContent).toContain('Assistentes externos');
    expect(root.textContent).toContain('Nenhuma senha, token ou credencial administrativa');
    expect(root.textContent).toContain('Acesso operacional completo');
    expect(root.textContent).toContain('responder novos clientes');
    expect(root.querySelector<HTMLInputElement>('#mcp-endpoint')?.value).toBe('https://mcp.example.invalid/mcp');
    const provider=root.querySelector<HTMLSelectElement>('#mcp-provider')!;
    expect([...provider.options].map(x=>x.value)).toEqual(['claude','gemini','grok','chatgpt','other']);
    expect(api.post).not.toHaveBeenCalled();
    f.destroy();
  });
  it('não permite registro se o serviço ainda não estiver habilitado',async()=>{
    const api={get:vi.fn(async()=>({enabled:false,endpoint:'',clients:[]})),post:vi.fn()};
    await TestBed.configureTestingModule({imports:[McpInboundPage],providers:[{provide:Api,useValue:api}]}).compileComponents();
    const f=TestBed.createComponent(McpInboundPage);f.detectChanges();await f.whenStable();f.detectChanges();
    const root:HTMLElement=f.nativeElement;
    expect(root.textContent).toContain('acesso externo permanece desligado');
    expect(root.querySelector<HTMLButtonElement>('button[type=submit]')?.disabled).toBe(true);
    expect(api.post).not.toHaveBeenCalled();f.destroy();
  });
  it('exibe opção de Buscador somente ao master e preserva o Client ID',async()=>{
    const id='12345678-1234-1234-1234-123456789abc';
    const api={get:vi.fn(async()=>({enabled:true,canUseSearch:true,endpoint:'https://mcp.example.invalid/mcp',clients:[{id,label:'Grok',provider:'grok',redirectUri:'https://grok.com/connectors-oauth-exchange-code/',scopes:'status:read',active:true,createdAt:1,lastAuthorizedAt:1}]})),post:vi.fn(async()=>null)};
    await TestBed.configureTestingModule({imports:[McpInboundPage],providers:[{provide:Api,useValue:api}]}).compileComponents();
    const f=TestBed.createComponent(McpInboundPage);f.detectChanges();await f.whenStable();f.detectChanges();
    const root:HTMLElement=f.nativeElement;
    const search=root.querySelector<HTMLInputElement>('input[formControlName=search]')!;
    expect(search.checked).toBe(false);
    const all=[...root.querySelectorAll('button')].find(b=>b.textContent?.includes('Acesso operacional completo'))!;
    all.click();f.detectChanges();expect(search.checked).toBe(false);
    [...root.querySelectorAll('button')].find(b=>b.textContent?.includes('Habilitar Buscador'))!.click();f.detectChanges();
    expect(api.post).not.toHaveBeenCalled();
    [...root.querySelectorAll('button')].find(b=>b.textContent?.includes('Confirmar permissão do Buscador'))!.click();
    await f.whenStable();f.detectChanges();
    expect(api.post).toHaveBeenCalledWith('/api/mcp/clients/'+id+'/search-permission',{});
    f.destroy();
  });
});
