import {Component,inject,signal} from '@angular/core';
import {ReactiveFormsModule,FormBuilder,Validators} from '@angular/forms';
import {ActivatedRoute,RouterLink} from '@angular/router';
import {Api,readableError} from '../core/api';
import {Icon} from '../core/icon';
interface AuthOptions{cadastro?:boolean;recuperacao?:boolean;cadastro_habilitado?:boolean;cadastro_demonstracao?:boolean;}
@Component({imports:[ReactiveFormsModule,RouterLink,Icon],templateUrl:'./recovery.html'})
export class RecoveryPage{
  private readonly api=inject(Api);private readonly route=inject(ActivatedRoute);
  protected readonly purpose=this.route.snapshot.queryParamMap.get('finalidade')==='cadastro'?'cadastro':'recuperacao';
  protected readonly sentUntil=signal(0);protected readonly info=signal('');protected readonly available=signal(false);protected readonly checking=signal(true);protected readonly step=signal<'email'|'codigo'|'done'>('email');protected readonly busy=signal(false);protected readonly error=signal('');
  protected readonly form=inject(FormBuilder).nonNullable.group({email:['',[Validators.required,Validators.email]],codigo:['',[Validators.required,Validators.pattern(/^\d{6}$/)]],senha:['',[Validators.required,Validators.minLength(14)]],confirmacao:['',Validators.required]});
  constructor(){void this.check();}
  private async check():Promise<void>{try{const r=await this.api.get<AuthOptions>('/api/auth/opcoes');this.available.set(this.purpose==='cadastro'?r.cadastro===true:r.recuperacao===true);}catch(e){this.error.set(readableError(e));}finally{this.checking.set(false);}}
  protected async requestCode():Promise<void>{if(!this.available()||this.form.controls.email.invalid)return;if(this.step()==='codigo'&&Date.now()<this.sentUntil()){this.error.set('Aguarde um minuto entre os envios.');return;}this.busy.set(true);this.error.set('');this.info.set('');
    try{const r=await this.api.post<{mensagem?:string}>('/api/auth/codigo',{email:this.form.controls.email.value.trim(),finalidade:this.purpose});this.sentUntil.set(Date.now()+60000);this.step.set('codigo');this.info.set(r.mensagem??'Confira sua caixa de entrada, se o código tiver sido enviado.');}
    catch(e){this.error.set(readableError(e));}finally{this.busy.set(false);}}
  protected async submit():Promise<void>{if(!this.available()||this.form.invalid)return;const v=this.form.getRawValue();if(v.senha!==v.confirmacao){this.error.set('As senhas não coincidem.');return;}
    this.busy.set(true);this.error.set('');try{await this.api.post('/api/auth/confirmar',{email:v.email,finalidade:this.purpose,codigo:v.codigo,senha:v.senha});this.step.set('done');this.form.reset();}
    catch(e){this.error.set(readableError(e));}finally{this.form.controls.senha.reset();this.form.controls.confirmacao.reset();this.busy.set(false);}}
}


