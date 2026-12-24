import {Component, computed, inject, signal, OnInit} from '@angular/core';
import {ReactiveFormsModule, FormBuilder, Validators} from '@angular/forms';
import {ActivatedRoute,RouterLink} from '@angular/router';
import {DatePipe} from '@angular/common';
import {Api,Task,Lead,arrayFrom,readableError} from '../core/api';
import {Icon} from '../core/icon';
@Component({imports:[ReactiveFormsModule,RouterLink,DatePipe,Icon],templateUrl:'./tasks.html'})
export class TasksPage implements OnInit{
  private readonly api=inject(Api);private readonly route=inject(ActivatedRoute);
  protected readonly rows=signal<Task[]|null>(null);protected readonly leads=signal<Lead[]>([]);
  protected readonly error=signal('');protected readonly info=signal('');protected readonly editorError=signal('');
  protected readonly busy=signal(false);protected readonly saving=signal(false);protected readonly editor=signal(false);
  protected readonly filter=signal('ABERTA');
  protected readonly filtered=computed(()=>(this.rows()??[]).filter(t=>!this.filter()||t.status===this.filter()));
  protected readonly form=inject(FormBuilder).nonNullable.group({titulo:['',[Validators.required,Validators.maxLength(255)]],descricao:[''],lead_id:[''],vence:['']});
  async ngOnInit():Promise<void>{await this.load();const lead=this.route.snapshot.queryParamMap.get('lead');if(lead)this.create(lead);}
  protected async load():Promise<void>{
    this.busy.set(true);this.error.set('');
    try{this.rows.set(arrayFrom<Task>(await this.api.get('/api/tarefas'),'tarefas'));}catch(e){this.error.set(readableError(e));}
    try{this.leads.set(arrayFrom<Lead>(await this.api.get('/api/leads'),'leads'));}catch{/* A agenda ainda funciona sem a lista de leads. */}
    this.busy.set(false);
  }
  protected create(lead=''):void{this.form.reset({titulo:'',descricao:'',lead_id:lead,vence:''});this.editorError.set('');this.editor.set(true);}
  protected async save():Promise<void>{
    if(this.form.invalid){this.form.markAllAsTouched();return;}
    this.saving.set(true);this.editorError.set('');this.info.set('');
    try{const data=this.form.getRawValue();const due=data.vence?new Date(data.vence).toISOString():undefined;
      await this.api.post('/api/tarefas',{titulo:data.titulo.trim(),descricao:data.descricao,lead_id:data.lead_id||undefined,vence_em:due});this.editor.set(false);this.info.set('Tarefa cadastrada.');await this.load();}
    catch(e){this.editorError.set(readableError(e));}finally{this.saving.set(false);}
  }
  protected async change(task:Task,status:'ABERTA'|'CONCLUIDA'|'CANCELADA'):Promise<void>{
    this.saving.set(true);this.error.set('');this.info.set('');
    try{await this.api.patch('/api/tarefas/'+encodeURIComponent(task.id),{status});this.info.set('Tarefa atualizada.');await this.load();}
    catch(e){this.error.set(readableError(e));}finally{this.saving.set(false);}
  }
  protected leadName(id:string|undefined):string{return this.leads().find(l=>l.id===id)?.nome??'Lead vinculado';}
  protected count(status:string):number{return (this.rows()??[]).filter(t=>t.status===status).length;}
}

