import {Component,inject,signal} from '@angular/core';
import {ActivatedRoute,Router,RouterLink} from '@angular/router';
import {Api,Session,readableError} from '../core/api';
interface Preview {label:string;provider:string;redirectUri:string;scopes:string}
@Component({imports:[RouterLink],templateUrl:'./mcp-consent.html',styles:[':host{display:block;max-width:680px;margin:8vh auto;padding:1rem}.consent-dest{overflow-wrap:anywhere}']})
export class McpConsentPage{
  private readonly api=inject(Api);private readonly session=inject(Session);private readonly route=inject(ActivatedRoute);private readonly router=inject(Router);
  protected readonly diagnosticRedirect=signal('');protected readonly preview=signal<Preview|null>(null);protected readonly error=signal('');protected readonly busy=signal(true);
  private readonly params:Record<string,string>={};
  constructor(){void this.load();}
  private async load():Promise<void>{
    const keys=['response_type','client_id','redirect_uri','scope','state','code_challenge','code_challenge_method','resource'];
    for(const key of keys){const values=this.route.snapshot.queryParamMap.getAll(key);if(values.length!==1||!values[0]){this.error.set('Solicitação OAuth incompleta. Reinicie a conexão no assistente.');this.busy.set(false);return;}this.params[key]=values[0];}
    // Reserved diagnostic client ID is never registered or granted. Show only the callback for manual configuration.
    if(this.params['client_id']==='00000000-0000-4000-8000-000000000001'){this.diagnosticRedirect.set(this.params['redirect_uri']);this.busy.set(false);return;}
    if(!await this.session.ensure()){const query=new URLSearchParams(this.params).toString();await this.router.navigate(['/entrar'],{queryParams:{mcp_return:'/mcp/autorizar?'+query}});return;}
    try{this.preview.set(await this.api.post<Preview>('/api/mcp/consent/preview',this.params));}catch(e){this.error.set(readableError(e));}finally{this.busy.set(false);}
  }
  protected async decide(decision:'allow'|'deny'):Promise<void>{
    if(this.busy()||!this.preview())return;
    this.busy.set(true);this.error.set('');
    try{const r=await this.api.post<{redirect:string}>('/api/mcp/consent',{...this.params,decision});const target=new URL(r.redirect),expected=new URL(this.preview()!.redirectUri);if(target.origin!==expected.origin||target.pathname!==expected.pathname||!(target.protocol==='https:'||(target.protocol==='http:'&&['localhost','127.0.0.1','[::1]'].includes(target.hostname)))||target.hash||target.username||target.password)throw new Error('Retorno do assistente inválido.');window.location.assign(target.href);}
    catch(e){this.error.set(readableError(e));this.busy.set(false);}
  }
}
