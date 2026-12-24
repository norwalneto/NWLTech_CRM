import { inject, Injectable, signal, computed } from '@angular/core';
import { HttpClient, HttpErrorResponse, HttpHeaders } from '@angular/common/http';
import { firstValueFrom } from 'rxjs';

export interface Account { id: string; empresa_id: string; email: string; papel: string; revisao: boolean; pode_buscar: boolean; }
export interface Lead { id:string; place_id?:string|null; nome:string; telefone:string; whatsapp_link?:string; endereco?:string; cidade:string; nicho:string; website:string; tem_site:boolean; avaliacao?:number; total_avaliacoes?:string; status_kanban:string; observacoes:string; criado_em?:string; }
export type LeadDraft = Pick<Lead,'nome'|'telefone'|'cidade'|'nicho'|'website'|'endereco'|'observacoes'|'status_kanban'>;
export interface Panel { total:number; em_andamento:number; fechados:number; perdidos:number; taxa_fechamento:number; etapas:Record<string,number>; tarefas_abertas:number; }
export interface Company { id:string; nome:string; descricao:string; website?:string; email_publico?:string; telefone_publico?:string; cidade?:string; documento?:string; tem_logo?:boolean; }
export interface Message { id:string|number; meta_id?: string; direcao:'sent'|'received'|string; tipo:string; texto:string; instante?:number; hora?:string; status?:string; origem_anuncio?:string|null; }
export interface Conversation { id:string; nome:string; telefone:string; bsuid?:string; lead_id?:string|null; ia_pausada:boolean; nao_lidas:number; janela_24h:boolean; janela_expira_em?: number; ultima_mensagem:string; ultima_direcao?:string; ultimo_id?:number; instante?: number; hora?:string; arquivada:boolean; mensagens?:Message[]; }
export interface Material {id:string;nome:string;tamanho:number;criado_em?:string;}
export interface AIConfig { modelo:string; instrucoes:string; conhecimento:string; exemplos:string; automatica:boolean; automatica_disponivel?:boolean; chave_configurada:boolean; origem_chave?:string; webhook_assinado?:boolean; core_automatico?:boolean; core_disponivel?:boolean; }
export interface AIReply {resposta:string;transferir?:boolean;materiais_consultados?:string[];}
export interface Task { id:string; titulo?:string; title?:string; descricao?:string; description?:string; status:string; lead_id?:string; origem?:string; source?:string; vencimento?:string|null; due_at?:string|null; vence_em?:string|null; criado_em?:string; }
export interface Insight { id?:string; titulo?:string; title?:string; descricao?:string; description?:string; motivo?:string; reason?:string; prioridade?:string; priority?:string; lead_id?:string; action?:string; evidencia?:string; tipo?:string; quantidade?:number; fonte?:string; acao?:string; resumo?:string; entidade_id?:string; criado_em?:string; }
export type RecordValue = Record<string,unknown>;

export function arrayFrom<T>(value:unknown,key:string):T[] {
  if(Array.isArray(value))return value as T[];
  if(value && typeof value==='object'){
    const list=(value as RecordValue)[key];
    if(Array.isArray(list))return list as T[];
  }
  throw new Error('O servidor retornou um formato inesperado.');
}
export function readableError(error:unknown):string {
  if(error instanceof HttpErrorResponse){
    if(error.status===0)return 'Sem conexão com o backend local. Verifique se o serviço está disponível.';
    if(error.status===401)return 'Sessão inválida ou expirada. Entre novamente.';
    if(error.status===403)return 'Acesso não permitido ou verificação de segurança expirada. Atualize a página e tente novamente.';
    if(error.status===404||error.status===501)return 'Esta funcionalidade ainda não está disponível no backend local.';
    if(error.status===503)return 'Serviço temporariamente indisponível. Tente novamente.';
    const data:unknown=error.error;
    if(data&&typeof data==='object'&&typeof(data as RecordValue)['detail']==='string')return String((data as RecordValue)['detail']).slice(0,500);
    return 'Não foi possível concluir. Código '+error.status+'.';
  }
  return error instanceof Error?error.message:'Não foi possível concluir esta operação.';
}
@Injectable({providedIn:'root'})
export class Api {
  private readonly http=inject(HttpClient);
  get<T>(path:string):Promise<T>{return firstValueFrom(this.http.get<T>(path,{withCredentials:true}));}
  post<T>(path:string,body:unknown={}):Promise<T>{return firstValueFrom(this.http.post<T>(path,body,{withCredentials:true}));}
  put<T>(path:string,body:unknown):Promise<T>{return firstValueFrom(this.http.put<T>(path,body,{withCredentials:true}));}
  patch<T>(path:string,body:unknown):Promise<T>{return firstValueFrom(this.http.patch<T>(path,body,{withCredentials:true}));}
  delete<T>(path:string):Promise<T>{return firstValueFrom(this.http.delete<T>(path,{withCredentials:true}));}
  getCompanyLogo():Promise<Blob>{return firstValueFrom(this.http.get('/api/empresa/logo',{withCredentials:true,responseType:'blob'}));}
  uploadCompanyLogo(file:File):Promise<unknown>{
    if(file.size===0||file.size>512*1024||!['image/png','image/jpeg'].includes(file.type))return Promise.reject(new Error('Escolha um arquivo PNG ou JPEG de até 512 KiB.'));
    return firstValueFrom(this.http.post('/api/empresa/logo',file,{withCredentials:true,headers:new HttpHeaders({'Content-Type':'application/octet-stream','X-CRM-Logo-Mime':file.type})}));
  }
  upload(file:File):Promise<unknown>{
    return firstValueFrom(this.http.post('/api/ia/materiais',file,{withCredentials:true,headers:new HttpHeaders({'Content-Type':'application/octet-stream','X-CRM-File-Name':encodeURIComponent(file.name)})}));
  }
}
@Injectable({providedIn:'root'})
export class Session {
  private readonly api=inject(Api);
  readonly account=signal<Account|null>(null);
  readonly checked=signal(false);
  readonly master=computed(()=>this.account()?.pode_buscar===true);
  private pending:Promise<Account|null>|undefined;
  ensure():Promise<Account|null>{
    if(this.checked())return Promise.resolve(this.account());
    this.pending??=this.refresh().finally(()=>{this.pending=undefined;});
    return this.pending;
  }
  async refresh():Promise<Account|null>{
    try{const a=await this.api.get<Account>('/api/auth/sessao');this.account.set(a);return a;}
    catch{this.account.set(null);return null;}
    finally{this.checked.set(true);}
  }
  async login(email:string,senha:string):Promise<void>{
    const demo=!email.includes('@'),prefix=demo?'/revisao/api/auth':'/api/auth';
    await this.api.post<Account>(prefix+'/login',demo?{usuario:email,senha}:{email,senha});
    // Verifica o cookie JWT e permite que o servidor emita/renove XSRF-TOKEN após autenticação.
    const a=await this.api.get<Account>(prefix+'/sessao');this.account.set(a);this.checked.set(true);
  }
  async logout():Promise<void>{
    await this.api.post('/api/auth/sair');this.account.set(null);this.checked.set(true);
  }
  expire():void{this.account.set(null);this.checked.set(true);}
}







