import {Component,computed,inject,signal} from '@angular/core';
import {FormBuilder,ReactiveFormsModule,Validators} from '@angular/forms';
import {Api,Session,readableError} from '../core/api';
import {Icon} from '../core/icon';

interface McpRegistration {id:string;nome:string;url:string;selecionado:boolean}
interface McpRegistry {registros:McpRegistration[];execucao_habilitada:boolean}
const path='/api/empresa/mcp-externos';

@Component({
  selector:'crm-mcp-outbound',
  imports:[ReactiveFormsModule,Icon],
  templateUrl:'./mcp-outbound.html',
  styles:[`
    .mcp-item{padding:13px 0;border-bottom:1px solid #b5dcea1a;display:grid;gap:9px}
    .mcp-item strong,.mcp-item p{overflow-wrap:anywhere}
    .mcp-row{display:flex;align-items:flex-start;justify-content:space-between;gap:8px;flex-wrap:wrap}
    .mcp-row .actions{flex-wrap:wrap}
    .mcp-editor{padding:14px 0;border-top:1px solid #b5dcea1a}
    .mcp-editor input{width:100%}
    .mcp-items{margin-top:12px}
  `]
})
export class McpOutboundPage {
  private readonly api=inject(Api);private readonly session=inject(Session);
  protected readonly canManage=computed(()=>{const a=this.session.account();return !!a&&!a.revisao&&(a.pode_buscar||a.papel==='owner');});
  protected readonly registry=signal<McpRegistry|null>(null);
  protected readonly selected=computed(()=>this.registry()?.registros.find(r=>r.selecionado)??null);
  protected readonly editing=signal<string|null>(null);protected readonly showEditor=signal(false);
  protected readonly pendingRemove=signal<string|null>(null);
  protected readonly busy=signal(false);protected readonly error=signal('');protected readonly info=signal('');
  protected readonly form=inject(FormBuilder).nonNullable.group({
    nome:['',[Validators.required,Validators.maxLength(100)]],
    url:['',[Validators.required,Validators.maxLength(1500)]]
  });
  constructor(){if(this.canManage())void this.load();}
  protected start(item?:McpRegistration):void {
    this.editing.set(item?.id??null);this.form.reset({nome:item?.nome??'',url:item?.url??''});
    this.showEditor.set(true);this.pendingRemove.set(null);this.error.set('');this.info.set('');
  }
  protected cancel():void {this.showEditor.set(false);this.editing.set(null);this.pendingRemove.set(null);this.form.reset();}
  private async run(action:()=>Promise<McpRegistry>,message=''):Promise<boolean>{
    if(!this.canManage()||this.busy())return false;
    this.busy.set(true);this.error.set('');this.info.set('');
    try{this.registry.set(await action());this.info.set(message);return true;}
    catch(e){this.error.set(readableError(e));return false;}
    finally{this.busy.set(false);}
  }
  protected async load():Promise<void>{await this.run(()=>this.api.get<McpRegistry>(path));}
  protected async save():Promise<void>{
    if(this.form.invalid||this.busy())return;
    const input=this.form.getRawValue(),id=this.editing();
    const saved=await this.run(()=>id?this.api.put<McpRegistry>(path+'/'+encodeURIComponent(id),input):this.api.post<McpRegistry>(path,input),
      'Cadastro salvo. Nenhuma conexão externa foi realizada.');
    if(saved)this.cancel();
  }
  protected async select(id:string):Promise<void>{
    await this.run(()=>this.api.post<McpRegistry>(path+'/'+encodeURIComponent(id)+'/selecionar',{}),
      'Preferência salva. O uso do MCP será habilitado somente após a implementação e autorização de conexão.');
  }
  protected async clear():Promise<void>{
    await this.run(()=>this.api.post<McpRegistry>(path+'/selecao/limpar',{}),'Preferência removida.');
  }
  protected async remove(id:string):Promise<void>{
    if(this.pendingRemove()!==id)return;
    const removed=await this.run(()=>this.api.delete<McpRegistry>(path+'/'+encodeURIComponent(id)),'Cadastro removido.');
    if(removed)this.pendingRemove.set(null);
  }
}
