import {Component,computed,effect,DestroyRef,ElementRef,inject,signal,OnInit,viewChild} from '@angular/core';
import {ReactiveFormsModule,FormBuilder,FormControl,Validators} from '@angular/forms';
import {ActivatedRoute,RouterLink} from '@angular/router';
import {DatePipe} from '@angular/common';
import {Api,AIReply,Conversation,Lead,Session,arrayFrom,readableError} from '../core/api';
import {canonicalPhone,matchesContact,phoneEquivalent} from '../core/contact';
import {WhatsAppTemplate,templateBody} from '../core/whatsapp-template';
import {Icon} from '../core/icon';
import {STAGES} from './overview';
type InboxFilter='all'|'unread'|'waiting'|'window'|'archive';
@Component({imports:[ReactiveFormsModule,DatePipe,RouterLink,Icon],templateUrl:'./inbox.html'})
export class InboxPage implements OnInit{
  private readonly api=inject(Api);private readonly session=inject(Session);private readonly threadArea=viewChild<ElementRef<HTMLElement>>('messageArea');private readonly route=inject(ActivatedRoute);private readonly destroy=inject(DestroyRef);
  protected readonly rows=signal<Conversation[]|null>(null);protected readonly leads=signal<Lead[]|null>(null);protected readonly current=signal<Conversation|null>(null);
  protected readonly loading=signal(false);protected readonly threadLoading=signal(false);protected readonly sending=signal(false);protected readonly suggesting=signal(false);
  protected readonly error=signal('');protected readonly threadError=signal('');protected readonly info=signal('');protected readonly aiDraft=signal<AIReply|null>(null);protected readonly contactError=signal('');
  protected readonly query=signal('');protected readonly filter=signal<InboxFilter>('all');protected readonly contactQuery=signal('');
  protected readonly filters:{key:InboxFilter;label:string}[]=[{key:'all',label:'Ativas'},{key:'unread',label:'Não lidas'},{key:'waiting',label:'A responder'},{key:'window',label:'Janela aberta'},{key:'archive',label:'Arquivo'}];
  protected readonly list=computed(()=>(this.rows()??[]).filter(c=>{
    const filter=this.filter();return !!c.arquivada===(filter==='archive')&&matchesContact(this.query(),[c.nome,c.ultima_mensagem],[c.telefone])&&
      (filter!=='unread'||(c.nao_lidas??0)>0)&&(filter!=='waiting'||c.ultima_direcao==='received')&&(filter!=='window'||c.janela_24h===true);
  }));
  protected readonly contactMatches=computed(()=>(this.leads()??[]).filter(l=>!!canonicalPhone(l.telefone)&&matchesContact(this.contactQuery(),[l.nome,l.cidade,l.nicho],[l.telefone])).slice(0,15));
  protected readonly compose=new FormControl('',{nonNullable:true,validators:[Validators.required,Validators.maxLength(4096)]});
  protected readonly draftContact=signal(false);protected readonly contactForm=inject(FormBuilder).nonNullable.group({telefone:['',Validators.required],nome:['']});
  protected readonly templates=signal<WhatsAppTemplate[]|null>(null);protected readonly templateError=signal('');protected readonly templateMode=signal(false);protected readonly selectedTemplate=signal('');
  protected readonly selectedTemplateData=computed(()=>this.templates()?.find(t=>t.name+'|'+t.language===this.selectedTemplate()));
  protected readonly templateBody=templateBody;
  protected readonly integrationEnabled=signal<boolean|null>(null);
  protected readonly linkedLead=signal<Lead|null>(null);protected readonly linkedLeadError=signal('');protected readonly linkedLeadLoading=signal(false);
  private readonly linkedLeadId=computed(()=>this.current()?.lead_id??null);
  protected leadStage(lead:Lead):string{return STAGES.find(s=>s.key===lead.status_kanban)?.label??lead.status_kanban;}
  protected leadColor(lead:Lead):string{return STAGES.find(s=>s.key===lead.status_kanban)?.color??'neutral';}
  private readonly drafts=new Map<string,string>();private readonly marking=new Set<string>();private request=0;private revision=0;private syncing=false;private active=true;private timer:number|undefined;
  constructor(){effect((cleanup)=>{const id=this.linkedLeadId();let valid=true;cleanup(()=>{valid=false;});this.linkedLead.set(null);this.linkedLeadError.set('');this.linkedLeadLoading.set(!!id);if(!id)return;void this.api.get<{lead:Lead}>('/api/leads/'+encodeURIComponent(id)).then(r=>{if(valid&&this.active&&this.linkedLeadId()===id){if(r.lead?.id!==id)throw new Error('O servidor não confirmou o lead vinculado.');this.linkedLead.set(r.lead);}}).catch(e=>{if(valid&&this.active)this.linkedLeadError.set(readableError(e));}).finally(()=>{if(valid&&this.active)this.linkedLeadLoading.set(false);});});this.destroy.onDestroy(()=>{this.active=false;if(this.timer!==undefined)window.clearInterval(this.timer);this.drafts.clear();});}
  async ngOnInit():Promise<void>{
    await Promise.all([this.load(),this.loadContacts(),this.api.get<{integracao_real_habilitada?:boolean;canal_revisao_provisionado?:boolean}>('/api/whatsapp/config').then(c=>this.integrationEnabled.set(c.integracao_real_habilitada===true&&(!this.session.account()?.revisao||c.canal_revisao_provisionado===true))).catch(()=>{})]);
    if(!this.active)return;
    const p=this.route.snapshot.queryParamMap,id=p.get('conversa'),phone=p.get('telefone');
    if(id){const c=this.rows()?.find(r=>r.id===id);if(c)await this.open(c);}
    else if(phone){const known=this.rows()?.find(c=>phoneEquivalent(c.telefone,phone));if(known)await this.open(known);else{this.newConversation();this.contactForm.reset({telefone:phone,nome:p.get('nome')??''});}}
    this.timer=window.setInterval(()=>{if(this.active&&document.visibilityState==='visible'&&!this.sending()&&!this.threadLoading())void this.load(false);},4000);
  }
  protected async loadContacts():Promise<void>{
    this.contactError.set('');try{const result=await this.api.get<unknown>('/api/leads');if(this.active)this.leads.set(arrayFrom<Lead>(result,'leads'));}catch(e){if(this.active)this.contactError.set(readableError(e));}
  }
  protected async load(interactive=true):Promise<void>{
    if(this.syncing||!this.active)return;this.syncing=true;if(interactive){this.loading.set(true);this.error.set('');}
    const version=this.revision;
    try{
      const list=arrayFrom<Conversation>(await this.api.get('/api/whatsapp/conversas?resumo=true&estado=todas'),'conversas');
      if(!this.active||version!==this.revision)return;
      this.rows.set(list);this.error.set('');
      // Update the detail without replacing local drafts, including echoes and delivery status.
      if(this.current()&&!this.threadLoading()&&!this.sending())await this.refreshActive(false);
    }catch(e){if(this.active&&version===this.revision)this.error.set(readableError(e));}
    finally{this.syncing=false;if(interactive)this.loading.set(false);}
  }
  protected initials(name:string):string{return (name||'?').trim().split(/\s+/).slice(0,2).map(n=>n[0]).join('').toUpperCase();}
  protected title(c:Conversation):string{return c.nome||c.telefone||'Contato';}
  protected chooseFilter(filter:InboxFilter):void{this.filter.set(filter);if(this.current()&&!!this.current()?.arquivada!==(filter==='archive'))this.back();}
  private rememberDraft():void{const id=this.current()?.id;if(!id)return;const value=this.compose.value;if(value)this.drafts.set(id,value);else this.drafts.delete(id);}
  private setConversation(c:Conversation):void{
    const previous=this.current();
    if(previous?.id===c.id&&previous.ultimo_id!==c.ultimo_id&&this.aiDraft()){this.aiDraft.set(null);this.info.set('O histórico mudou; solicite uma nova sugestão de IA.');}
    const area=this.threadArea()?.nativeElement;const nearEnd=!area||area.scrollHeight-area.scrollTop-area.clientHeight<100;const changed=previous?.id!==c.id||!previous?.mensagens||previous.ultimo_id!==c.ultimo_id;
    this.current.set(c);const {mensagens:ignored,...summary}=c;void ignored;
    this.rows.update(list=>list?list.map(row=>row.id===c.id?{...row,...summary}:row):list);
    if(changed&&nearEnd)window.requestAnimationFrame(()=>{const el=this.threadArea()?.nativeElement;if(el)el.scrollTop=el.scrollHeight;});
    if(c.arquivada&&this.filter()!=='archive')this.filter.set('archive');else if(!c.arquivada&&this.filter()==='archive')this.filter.set('all');
  }
  protected async open(c:Conversation):Promise<void>{
    if(this.sending()||!this.active)return;
    this.rememberDraft();this.current.set(c);this.compose.setValue(this.drafts.get(c.id)??'');this.aiDraft.set(null);this.threadError.set('');this.info.set('');this.draftContact.set(false);this.templateMode.set(false);this.selectedTemplate.set('');++this.request;++this.revision;
    if(c.arquivada)this.filter.set('archive');else if(this.filter()==='archive')this.filter.set('all');
    await this.refreshActive(true);
  }
  private async refreshActive(interactive:boolean):Promise<void>{
    const c=this.current();if(!c||!this.active)return;const seq=this.request,revision=this.revision;if(interactive)this.threadLoading.set(true);
    try{const r=await this.api.get<{conversa:Conversation}>('/api/whatsapp/conversas/'+encodeURIComponent(c.id));
      if(!this.active||seq!==this.request||revision!==this.revision||!r.conversa)return;
      this.setConversation(r.conversa);this.threadError.set('');await this.markVisible(r.conversa,false);
    }catch(e){if(this.active&&seq===this.request&&revision===this.revision)this.threadError.set(readableError(e));}
    finally{if(interactive&&seq===this.request)this.threadLoading.set(false);}
  }
  protected back():void{this.rememberDraft();++this.request;++this.revision;this.current.set(null);this.draftContact.set(false);this.threadLoading.set(false);this.threadError.set('');this.compose.reset();this.aiDraft.set(null);}
  protected newConversation():void{this.back();this.info.set('');this.contactForm.reset({telefone:'',nome:''});this.contactQuery.set('');this.templateMode.set(false);this.selectedTemplate.set('');this.draftContact.set(true);void this.loadContacts();}
  protected async chooseContact(lead:Lead):Promise<void>{
    if(!canonicalPhone(lead.telefone))return;const known=this.rows()?.find(c=>phoneEquivalent(c.telefone,lead.telefone));if(known){await this.open(known);return;}
    this.contactForm.reset({telefone:lead.telefone,nome:lead.nome});this.contactQuery.set('');
  }
  protected async findExisting():Promise<void>{const phone=this.contactForm.controls.telefone.value;const known=this.rows()?.find(c=>phoneEquivalent(c.telefone,phone));if(known)await this.open(known);else this.info.set('Nenhuma conversa anterior encontrada para este telefone nos registros carregados. Use um modelo aprovado.');}
  protected async refreshThread():Promise<void>{if(this.syncing)return;await this.load();}
  private async markVisible(c:Conversation,manual:boolean):Promise<void>{
    if(!c.nao_lidas||document.visibilityState!=='visible'||this.marking.has(c.id)||this.current()?.id!==c.id)return;
    const last=(c.mensagens??[]).reduce((max,m)=>Math.max(max,Number(m.id)||0),Math.max(0,Number(c.ultimo_id)||0));
    if(!last)return;this.marking.add(c.id);const seq=this.request,rev=this.revision;
    try{const r=await this.api.post<{conversa?:Conversation}>('/api/whatsapp/conversas/'+encodeURIComponent(c.id)+'/ler',{mensagem_id:last});
      if(this.active&&seq===this.request&&rev===this.revision&&this.current()?.id===c.id&&r.conversa)this.setConversation(r.conversa);
    }catch(e){if(manual&&seq===this.request)this.threadError.set(readableError(e));}finally{this.marking.delete(c.id);}
  }
  protected async markRead():Promise<void>{const c=this.current();if(c)await this.markVisible(c,true);}
  protected async archive():Promise<void>{
    const c=this.current();if(!c||this.sending())return;this.sending.set(true);this.threadError.set('');++this.revision;
    try{await this.api.put('/api/whatsapp/conversas/'+encodeURIComponent(c.id)+'/arquivamento',{arquivada:!c.arquivada,motivo:c.arquivada?'':'Organização do atendimento'});this.back();this.info.set(c.arquivada?'Conversa reaberta.':'Conversa arquivada.');}
    catch(e){this.threadError.set(readableError(e));}finally{this.sending.set(false);await this.load();}
  }
  protected async aiSuggest():Promise<void>{
    const c=this.current();if(!c)return;this.suggesting.set(true);this.threadError.set('');this.aiDraft.set(null);const last=c.ultimo_id;
    try{const r=await this.api.post<AIReply>('/api/ia/conversas/'+encodeURIComponent(c.id)+'/sugerir',{});
      if(this.current()?.id===c.id&&this.current()?.ultimo_id===last)this.aiDraft.set(r);else if(this.current()?.id===c.id)this.info.set('O histórico mudou; solicite uma nova sugestão.');}
    catch(e){if(this.current()?.id===c.id)this.threadError.set(readableError(e));}finally{this.suggesting.set(false);}
  }
  protected insertDraft():void{const value=this.aiDraft()?.resposta;if(value){this.compose.setValue([this.compose.value.trim(),value].filter(Boolean).join('\n\n').slice(0,4096));this.aiDraft.set(null);this.info.set('Rascunho inserido. Revise antes de enviar.');}}
  protected async pauseAI():Promise<void>{
    const c=this.current();if(!c)return;this.sending.set(true);this.threadError.set('');++this.revision;
    try{const r=await this.api.patch<{pausada:boolean}>('/api/ia/conversas/'+encodeURIComponent(c.id),{pausada:!c.ia_pausada});if(typeof r.pausada==='boolean'&&this.current()?.id===c.id)this.setConversation({...c,ia_pausada:r.pausada});}
    catch(e){this.threadError.set(readableError(e));}finally{this.sending.set(false);await this.load();}
  }
  protected async toggleTemplates():Promise<void>{
    this.templateMode.set(!this.templateMode());this.templateError.set('');
    if(this.templateMode()&&this.templates()===null){try{const r=await this.api.get<unknown>('/api/whatsapp/templates?apenas_aprovados=true');this.templates.set(arrayFrom<WhatsAppTemplate>(r,'templates').filter(t=>t.status==='APPROVED'));}catch(e){this.templateError.set(readableError(e));}}
  }
  protected async send(template=false):Promise<void>{
    const c=this.current(),contact=this.contactForm.getRawValue(),value=this.compose.value.trim();
    if(this.integrationEnabled()!==true||this.sending()||(!c&&(!this.draftContact()||!canonicalPhone(contact.telefone))))return;
    if(!template&&(!c?.janela_24h||!value||this.compose.invalid))return;
    const chosen=this.selectedTemplateData();if(template&&(!chosen||chosen.status!=='APPROVED'))return;
    this.sending.set(true);this.threadError.set('');this.info.set('');++this.revision;
    let result:Conversation|null=null;
    try{
      const base={conversa_id:c?.id??null,telefone:c?.telefone??contact.telefone,nome_contato:c?.nome??contact.nome};
      const r=await this.api.post<{conversa?:Conversation}>('/api/whatsapp/'+(template?'enviar-template':'enviar'),template&&chosen?{...base,template_nome:chosen.name,idioma:chosen.language}:{...base,mensagem:value});
      if(!r.conversa?.id)throw new Error('O envio respondeu, mas o histórico não foi confirmado. Atualize antes de repetir.');
      result=r.conversa;
      if(!template){this.compose.reset();if(c)this.drafts.delete(c.id);}
      this.draftContact.set(false);this.templateMode.set(false);
    }catch(e){this.threadError.set(readableError(e));}finally{this.sending.set(false);}
    if(result){await this.open(result);this.info.set('Mensagem aceita e registrada pelo serviço. Confira o status de entrega.');await this.load();}
  }
}


