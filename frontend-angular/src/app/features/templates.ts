import {Component,computed,inject,signal} from '@angular/core';
import {ReactiveFormsModule,FormBuilder,Validators} from '@angular/forms';
import {RouterLink} from '@angular/router';
import {Api,RecordValue,Session,arrayFrom,readableError} from '../core/api';
import {Icon} from '../core/icon';
import {WhatsAppTemplate as Template,templateBody,templateStatus} from '../core/whatsapp-template';
@Component({imports:[ReactiveFormsModule,RouterLink,Icon],templateUrl:'./templates.html'})
export class TemplatesPage{
  private readonly api=inject(Api);private readonly session=inject(Session);protected readonly body=templateBody; protected readonly statusLabel=templateStatus;protected readonly items=signal<Template[]|null>(null);protected readonly error=signal('');protected readonly info=signal('');protected readonly busy=signal(false);protected readonly allowed=signal(false);protected readonly confirm=signal(false);protected readonly query=signal('');protected readonly filter=signal('');protected readonly partial=signal(false);
  protected readonly form=inject(FormBuilder).nonNullable.group({nome:['',[Validators.required,Validators.pattern(/^[a-z0-9_]+$/)]],corpo:['',[Validators.required,Validators.maxLength(1024)]],categoria:['UTILITY'],idioma:['pt_BR']});
  protected readonly filtered=computed(()=>{const q=this.query().trim().toLowerCase();return(this.items()??[]).filter(t=>(!this.filter()||t.status===this.filter())&&(!q||[t.name,templateBody(t),t.language].some(s=>s?.toLowerCase().includes(q))));});
  constructor(){void this.check();}
  private async check():Promise<void>{try{const r=await this.api.get<{integracao_real_habilitada?:boolean;canal_revisao_provisionado?:boolean}>('/api/whatsapp/config');this.allowed.set(r.integracao_real_habilitada===true&&(!this.session.account()?.revisao||r.canal_revisao_provisionado===true));}catch(e){this.error.set(readableError(e));}await this.load();}
  protected async load():Promise<void>{this.busy.set(true);this.error.set('');try{const r=await this.api.get<RecordValue>('/api/whatsapp/templates');this.items.set(arrayFrom<Template>(r,'templates'));this.partial.set(r['completa']===false);}catch(e){this.error.set(readableError(e));}finally{this.busy.set(false);}}
  protected async create():Promise<void>{if(!this.confirm()||this.form.invalid||!this.allowed())return;this.busy.set(true);this.error.set('');this.info.set('');this.confirm.set(false);
    try{const r=await this.api.post<RecordValue>('/api/whatsapp/criar-template',this.form.getRawValue());if(r['sucesso']===false)throw new Error('O backend não confirmou a criação.');
      const meta=r['resposta_meta'];const status=meta&&typeof meta==='object'?(meta as RecordValue)['status']:undefined;this.info.set('Solicitação processada. Status: '+templateStatus(typeof status==='string'?status:typeof r['status_meta']==='string'?r['status_meta']:undefined)+'.');this.form.reset({nome:'',corpo:'',categoria:'UTILITY',idioma:'pt_BR'});await this.load();}
    catch(e){this.error.set(readableError(e));}finally{this.busy.set(false);}}
}



