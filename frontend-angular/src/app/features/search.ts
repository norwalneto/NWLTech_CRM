import {Component,inject,signal} from '@angular/core';
import {ReactiveFormsModule,FormBuilder,Validators} from '@angular/forms';
import {RouterLink} from '@angular/router';
import {Api,RecordValue,readableError} from '../core/api';
import {Icon} from '../core/icon';
@Component({imports:[ReactiveFormsModule,RouterLink,Icon],templateUrl:'./search.html'})
export class SearchPage{
  private readonly api=inject(Api);protected readonly busy=signal(false);protected readonly confirm=signal(false);protected readonly error=signal('');protected readonly result=signal<RecordValue|null>(null);
  protected readonly form=inject(FormBuilder).nonNullable.group({nicho:['',Validators.required],cidade:[''],estado:[''],raio_km:[15,[Validators.required,Validators.min(1),Validators.max(100)]],max_resultados:[20,[Validators.required,Validators.min(1),Validators.max(80)]],apenas_sem_site:[false]});
  protected prepare():void{if(this.form.invalid)return;const d=this.form.getRawValue();if(!d.cidade.trim()&&!d.estado.trim()){this.error.set('Informe ao menos a cidade ou estado.');return;}this.error.set('');this.confirm.set(true);}
  protected async execute():Promise<void>{if(!this.confirm()||this.form.invalid)return;this.busy.set(true);this.error.set('');this.confirm.set(false);this.result.set(null);
    try{const r=await this.api.post<RecordValue>('/api/buscar',this.form.getRawValue());if(r['sucesso']!==true)throw new Error('O backend não confirmou a busca.');this.result.set(r);}
    catch(e){this.error.set(readableError(e));}finally{this.busy.set(false);}}
}


