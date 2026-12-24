import {Component, computed, inject, input, OnInit, signal} from '@angular/core';
import {FormsModule, ReactiveFormsModule, FormBuilder, Validators} from '@angular/forms';
import {ActivatedRoute, RouterLink} from '@angular/router';
import {Api,Lead,LeadDraft,arrayFrom,readableError,RecordValue} from '../core/api';
import {Icon} from '../core/icon';
import {STAGES} from './overview';
import {canonicalPhone,matchesContact,safeWebsite} from '../core/contact';
@Component({imports:[FormsModule,ReactiveFormsModule,RouterLink,Icon],templateUrl:'./leads.html'})
export class LeadsPage implements OnInit{
  private readonly api=inject(Api);private readonly route=inject(ActivatedRoute);private readonly fb=inject(FormBuilder);
  readonly mode=input<'pipeline'|'clients'>('pipeline');
  protected readonly rows=signal<Lead[]|null>(null);protected readonly error=signal('');protected readonly editorError=signal('');protected readonly info=signal('');
  protected readonly busy=signal(false);protected readonly saving=signal(false);protected readonly editor=signal(false);protected readonly selected=signal<Lead|null>(null);
  protected readonly query=signal('');protected readonly stageFilter=signal('');protected readonly siteFilter=signal('');protected readonly withPhone=signal(false);protected readonly confirmCleanup=signal(false);protected readonly confirmDelete=signal(false);protected readonly dragging=signal<string|null>(null);
  protected readonly stages=STAGES;
  protected readonly form=this.fb.nonNullable.group({nome:['',Validators.required],telefone:[''],cidade:[''],nicho:[''],website:[''],endereco:[''],observacoes:[''],status_kanban:['NOVO']});
  protected readonly filtered=computed(()=>(this.rows()??[]).filter(row=>(!this.stageFilter()||row.status_kanban===this.stageFilter())&&(!this.siteFilter()||(this.siteFilter()==='com')===row.tem_site)&&(!this.withPhone()||!!canonicalPhone(row.telefone))&&matchesContact(this.query(),[row.nome,row.cidade,row.nicho],[row.telefone])));
  protected readonly noPhoneCount=computed(()=>(this.rows()??[]).filter(row=>!canonicalPhone(row.telefone)).length);
  protected readonly phone=canonicalPhone; protected readonly websiteLink=safeWebsite;
  async ngOnInit():Promise<void>{await this.load();if(this.route.snapshot.queryParamMap.get('novo')==='1')this.create();else{const id=this.route.snapshot.queryParamMap.get('lead');const row=this.rows()?.find(r=>r.id===id);if(row)this.edit(row);}}
  protected async load():Promise<void>{this.busy.set(true);this.error.set('');try{this.rows.set(arrayFrom<Lead>(await this.api.get('/api/leads'),'leads'));}catch(e){this.error.set(readableError(e));}finally{this.busy.set(false);}}
  protected byStage(key:string):Lead[]{return this.filtered().filter(l=>l.status_kanban===key);}
  protected initials(name:string):string{return name.trim().split(/\s+/).slice(0,2).map(n=>n[0]).join('').toUpperCase();}
  protected stageLabel(key:string):string{return STAGES.find(s=>s.key===key)?.label??key;}
  protected stageColor(key:string):string{return STAGES.find(s=>s.key===key)?.color??'blue';}
  private focusReturn:HTMLElement|null=null;
  private focusEditor():void{this.focusReturn=document.activeElement as HTMLElement|null;window.requestAnimationFrame(()=>document.getElementById('lead-name')?.focus());this.suggestions.set(null);this.suggestionError.set('');}
  protected create(stage='NOVO'):void{this.focusEditor();this.selected.set(null);this.form.reset({nome:'',telefone:'',cidade:'',nicho:'',website:'',endereco:'',observacoes:'',status_kanban:stage});this.editorError.set('');this.confirmDelete.set(false);this.editor.set(true);}
  protected edit(row:Lead):void{this.focusEditor();this.selected.set(row);this.form.reset({nome:row.nome,telefone:row.telefone??'',cidade:row.cidade??'',nicho:row.nicho??'',website:row.website??'',endereco:row.endereco??'',observacoes:row.observacoes??'',status_kanban:row.status_kanban});this.editorError.set('');this.confirmDelete.set(false);this.editor.set(true);}
  protected close():void{if(!this.saving()){this.editor.set(false);this.selected.set(null);this.confirmDelete.set(false);this.focusReturn?.focus();}}
  protected async save():Promise<void>{
    if(this.form.invalid){this.form.markAllAsTouched();return;}
    this.saving.set(true);this.editorError.set('');this.info.set('');
    try{const value=this.form.getRawValue() as LeadDraft;const body={...value,nome:value.nome.trim()};const row=this.selected();
      if(row)await this.api.patch('/api/leads/'+encodeURIComponent(row.id),body);else await this.api.post('/api/leads',body);
      this.editor.set(false);this.selected.set(null);this.info.set(row?'Lead atualizado.':'Lead cadastrado.');await this.load();
    }catch(e){this.editorError.set(readableError(e));}finally{this.saving.set(false);}
  }
  protected async cleanMissingPhones():Promise<void>{if(!this.confirmCleanup()||this.saving())return;this.saving.set(true);this.error.set('');this.info.set('');
    try{const result=await this.api.delete<{removidos?:number;leads?:Lead[]}>('/api/leads/limpar-sem-telefone');this.confirmCleanup.set(false);if(Array.isArray(result.leads))this.rows.set(result.leads);else await this.load();this.info.set(typeof result.removidos==='number'?result.removidos+' lead(s) removido(s) conforme o backend.':'Limpeza processada; lista atualizada.');}
    catch(e){this.error.set(readableError(e));}finally{this.saving.set(false);}}
  protected async remove():Promise<void>{
    const row=this.selected();if(!row||!this.confirmDelete())return;
    this.saving.set(true);this.editorError.set('');
    try{await this.api.delete('/api/leads/'+encodeURIComponent(row.id));this.editor.set(false);this.selected.set(null);this.info.set('Lead removido.');await this.load();}
    catch(e){this.editorError.set(readableError(e));}finally{this.saving.set(false);}
  }
  protected drag(event:DragEvent,id:string):void{this.dragging.set(id);event.dataTransfer?.setData('text/plain',id);if(event.dataTransfer)event.dataTransfer.effectAllowed='move';}
  protected allowDrop(event:DragEvent):void{event.preventDefault();if(event.dataTransfer)event.dataTransfer.dropEffect='move';}
  protected async drop(event:DragEvent,stage:string):Promise<void>{event.preventDefault();const id=this.dragging();this.dragging.set(null);const row=this.rows()?.find(r=>r.id===id);if(!row||row.status_kanban===stage||this.saving())return;await this.move(row,stage);}
  protected async move(row:Lead,stage:string):Promise<void>{
    this.saving.set(true);this.error.set('');this.info.set('');
    try{await this.api.patch('/api/leads/'+encodeURIComponent(row.id),{status_kanban:stage});this.info.set('Etapa atualizada.');await this.load();}
    catch(e){this.error.set(readableError(e));}finally{this.saving.set(false);}
  }
  protected readonly suggestions=signal<RecordValue|null>(null);protected readonly suggesting=signal(false);protected readonly suggestionError=signal('');
  protected async suggest():Promise<void>{const row=this.selected();if(!row)return;this.suggesting.set(true);this.suggestions.set(null);this.suggestionError.set('');
    try{this.suggestions.set(await this.api.post<RecordValue>('/api/ia/insights',{lead_id:row.id}));}catch(e){this.suggestionError.set(readableError(e));}finally{this.suggesting.set(false);}}
}




