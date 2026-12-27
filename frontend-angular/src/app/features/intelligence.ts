import {Component, inject, signal} from '@angular/core';
import {ReactiveFormsModule, FormBuilder, Validators} from '@angular/forms';
import {RouterLink} from '@angular/router';
import {Api,Session,AIConfig,AIReply,Insight,Material,arrayFrom,readableError} from '../core/api';
import {Icon} from '../core/icon';
interface DotConfig {modo_teste?:boolean;mcp_configurado:boolean;mcp_ativo:boolean;envio_dot_habilitado:boolean;api_automatica:boolean;pendentes_novas:number;respondidas_dot:number;ultima_resposta:number;inicio_automacao:number;conectado:boolean;}
@Component({imports:[ReactiveFormsModule,RouterLink,Icon],templateUrl:'./intelligence.html'})
export class IntelligencePage{
  private readonly api=inject(Api);private readonly fb=inject(FormBuilder);protected readonly session=inject(Session);
  protected readonly dot=signal<DotConfig|null>(null);protected readonly dotBusy=signal(false);protected readonly dotError=signal('');
  protected readonly config=signal<AIConfig|null>(null);protected readonly materials=signal<Material[]|null>(null);protected readonly insights=signal<Insight[]|null>(null);
  protected readonly error=signal('');protected readonly materialsError=signal('');protected readonly insightsError=signal('');protected readonly info=signal('');
  protected readonly busy=signal(false);protected readonly saving=signal(false);protected readonly uploading=signal(false);protected readonly testing=signal(false);
  protected readonly files=signal<File[]>([]);protected readonly confirmMaterial=signal<string|null>(null);protected readonly removeKey=signal(false);
  protected readonly answer=signal<AIReply|null>(null);protected readonly insightAnswer=signal<Record<string,unknown>|null>(null);protected readonly testError=signal('');protected readonly analysisError=signal('');
  protected readonly form=this.fb.nonNullable.group({modelo:['',Validators.required],instrucoes:[''],conhecimento:[''],exemplos:[''],chave_api:[''],automatica:[false],core_automatico:[false]});
  protected readonly testForm=this.fb.nonNullable.group({mensagem:['',[Validators.required,Validators.maxLength(1600)]]});
  constructor(){void this.load();}
  private populate(data:AIConfig):void{
    this.config.set(data);this.form.reset({modelo:data.modelo??'',instrucoes:data.instrucoes??'',conhecimento:data.conhecimento??'',exemplos:data.exemplos??'',chave_api:'',automatica:data.automatica===true,core_automatico:data.core_automatico===true});
    if(data.automatica_disponivel===true&&data.webhook_assinado===true)this.form.controls.automatica.enable();else this.form.controls.automatica.disable();
    if(data.core_disponivel===true)this.form.controls.core_automatico.enable();else this.form.controls.core_automatico.disable();
  }
  protected async load():Promise<void>{
    this.busy.set(true);this.error.set('');this.insightsError.set('');
    await Promise.all([this.api.get<AIConfig>('/api/ia/config').then(r=>this.populate(r)).catch(e=>this.error.set(readableError(e))),
      this.loadDot(),this.loadMaterials(),this.api.get('/api/ia/insights').then(r=>this.insights.set(arrayFrom<Insight>(r,'insights'))).catch(e=>this.insightsError.set(readableError(e)))]);
    this.busy.set(false);
  }
  protected async loadDot():Promise<void>{
    if(!this.session.master())return;
    this.dotError.set('');
    try{this.dot.set(await this.api.get<DotConfig>('/api/ia/dot'));}
    catch(e){this.dot.set(null);this.dotError.set(readableError(e));}
  }
  protected async toggleDot():Promise<void>{
    const state=this.dot();if(!state||!state.mcp_configurado||this.dotBusy())return;
    this.dotBusy.set(true);this.dotError.set('');
    try{this.dot.set(await this.api.put<DotConfig>('/api/ia/dot',{ativo:!state.mcp_ativo}));}
    catch(e){this.dotError.set(readableError(e));}
    finally{this.dotBusy.set(false);}
  }
  protected dotTime(epoch:number):string{
    return epoch>0?new Date(epoch*1000).toLocaleString('pt-BR',{dateStyle:'short',timeStyle:'short'}):'Nenhuma nesta sessão';
  }
  protected async save(remover=false):Promise<void>{
    if(this.form.invalid||!this.config())return;this.saving.set(true);this.error.set('');this.info.set('');
    try{const value=this.form.getRawValue();let key=value.chave_api.trim();const body={modelo:value.modelo.trim(),instrucoes:value.instrucoes,conhecimento:value.conhecimento,exemplos:value.exemplos,automatica:!remover&&value.automatica&&this.config()?.automatica_disponivel===true&&this.config()?.webhook_assinado===true,core_automatico:!remover&&value.core_automatico&&this.config()?.core_disponivel===true,remover_chave:remover,...(key&&!remover?{chave_api:key}:{})};
      this.populate(await this.api.put<AIConfig>('/api/ia/config',body));key='';this.removeKey.set(false);this.info.set(remover?'Chave removida.':'Configuração salva.');void this.loadDot();
    }catch(e){this.error.set(readableError(e));}finally{this.form.controls.chave_api.reset();this.saving.set(false);}
  }
  protected async loadMaterials():Promise<void>{
    this.materialsError.set('');
    try{this.materials.set(arrayFrom<Material>(await this.api.get('/api/ia/materiais'),'materiais'));}
    catch(e){this.materialsError.set(readableError(e));}
  }
  protected selectFiles(event:Event):void{
    const element=event.target as HTMLInputElement;this.files.set(Array.from(element.files??[]));element.value='';
  }
  protected async upload():Promise<void>{
    if(!this.files().length)return;this.uploading.set(true);this.materialsError.set('');this.info.set('');
    const errors:string[]=[];let count=0;
    try{if(this.files().length>12)throw new Error('Selecione até 12 arquivos.');
      for(const file of this.files()){try{if(!/\.(txt|md)$/i.test(file.name)||file.size>128*1024)throw new Error('Use .txt ou .md de até 128 KB.');await this.api.upload(file);count++;}
        catch(e){errors.push(file.name+': '+readableError(e));}
      }
      this.files.set([]);await this.loadMaterials();this.info.set(count?count+' arquivo(s) incluído(s).':'');if(errors.length)this.materialsError.set(errors.join(' · '));
    }catch(e){this.materialsError.set(readableError(e));}finally{this.uploading.set(false);}
  }
  protected async remove(id:string):Promise<void>{if(this.confirmMaterial()!==id)return;this.uploading.set(true);this.materialsError.set('');
    try{await this.api.delete('/api/ia/materiais/'+encodeURIComponent(id));this.confirmMaterial.set(null);await this.loadMaterials();}catch(e){this.materialsError.set(readableError(e));}finally{this.uploading.set(false);}}
  protected async test():Promise<void>{if(this.testForm.invalid)return;this.testing.set(true);this.answer.set(null);this.testError.set('');
    try{this.answer.set(await this.api.post<AIReply>('/api/ia/testar',this.testForm.getRawValue()));}catch(e){this.testError.set(readableError(e));}finally{this.testing.set(false);}}
  protected async getAnalysis():Promise<void>{this.testing.set(true);this.insightAnswer.set(null);this.analysisError.set('');
    try{this.insightAnswer.set(await this.api.post<Record<string,unknown>>('/api/ia/insights',{}));}catch(e){this.analysisError.set(readableError(e));}finally{this.testing.set(false);}}
}


