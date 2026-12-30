import {Component,inject,signal} from '@angular/core';
import {ReactiveFormsModule,FormBuilder,Validators} from '@angular/forms';
import {DatePipe} from '@angular/common';
import {Api,readableError} from '../core/api';
import {Icon} from '../core/icon';
interface Client {id:string;label:string;provider:string;redirectUri:string;scopes:string;active:boolean;createdAt:number;lastAuthorizedAt:number|null}
interface State {enabled:boolean;endpoint:string;clients:Client[]}
@Component({selector:'crm-mcp-inbound',imports:[ReactiveFormsModule,Icon,DatePipe],templateUrl:'./mcp-inbound.html',styles:['.mcp-url {overflow-wrap:anywhere}.mcp-row{align-items:start}.mcp-meta{font-size:.85rem;overflow-wrap:anywhere}.mcp-permission {display:flex;align-items:center;gap:.6rem}.mcp-permission input {width:auto;flex:none}']})
export class McpInboundPage{
  private readonly api=inject(Api);private readonly fb=inject(FormBuilder);
  protected readonly state=signal<State|null>(null);protected readonly busy=signal(false);protected readonly error=signal('');protected readonly notice=signal('');protected readonly confirming=signal('');
  protected readonly form=this.fb.nonNullable.group({label:['',Validators.required],provider:['claude',Validators.required],redirectUri:['',Validators.required],status:[true],profile:[false],crmRead:[false],crmWrite:[false],waRead:[false],waWrite:[false]});
  constructor(){this.form.controls.provider.valueChanges.subscribe(provider=>{if(!this.form.controls.redirectUri.value||this.form.controls.redirectUri.pristine){this.form.controls.redirectUri.setValue(provider==='claude'?'https://claude.ai/api/mcp/auth_callback':provider==='gemini'?'http://localhost:7777/oauth/callback':'');}});this.form.controls.redirectUri.setValue('https://claude.ai/api/mcp/auth_callback');void this.load();}
  protected async load():Promise<void>{this.busy.set(true);this.error.set('');try{this.state.set(await this.api.get<State>('/api/mcp/clients'));}catch(e){this.error.set(readableError(e));}finally{this.busy.set(false);}}
  protected selectAll():void{this.form.patchValue({status:true,profile:true,crmRead:true,crmWrite:true,waRead:true,waWrite:true});}
  protected async add():Promise<void>{if(this.busy()||this.form.invalid||!this.state()?.enabled)return;const v=this.form.getRawValue();if(!v.status&&!v.profile&&!v.crmRead&&!v.crmWrite&&!v.waRead&&!v.waWrite){this.error.set('Selecione ao menos uma permissão.');return;}this.busy.set(true);this.error.set('');this.notice.set('');
    try{const result=await this.api.post<{clientId:string}>('/api/mcp/clients',{label:v.label,provider:v.provider,redirectUri:v.redirectUri,scopes:[v.status?'status:read':'',v.profile?'profile:read':'',v.crmRead?'crm:read':'',v.crmWrite?'crm:write':'',v.waRead?'whatsapp:read':'',v.waWrite?'whatsapp:write':''].filter(Boolean).join(' ')});this.notice.set('Aplicativo cadastrado. Use o identificador '+result.clientId+' no cliente OAuth. Nenhum acesso foi concedido ainda.');this.form.reset({label:'',provider:'claude',redirectUri:'https://claude.ai/api/mcp/auth_callback',status:true,profile:false,crmRead:false,crmWrite:false,waRead:false,waWrite:false});await this.load();}catch(e){this.error.set(readableError(e));}finally{this.busy.set(false);}}
  protected async revoke(id:string):Promise<void>{if(this.confirming()!==id||this.busy())return;this.busy.set(true);try{await this.api.delete('/api/mcp/clients/'+encodeURIComponent(id));this.confirming.set('');this.notice.set('Acesso revogado. Os tokens deste aplicativo deixaram de funcionar.');await this.load();}catch(e){this.error.set(readableError(e));}finally{this.busy.set(false);}}
}
