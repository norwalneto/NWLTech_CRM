import {Component,inject,signal} from '@angular/core';
import {FormBuilder,ReactiveFormsModule,Validators} from '@angular/forms';
import {Router,RouterLink} from '@angular/router';
import {Api,readableError} from '../core/api';
import {Icon} from '../core/icon';
@Component({imports:[ReactiveFormsModule,RouterLink,Icon],templateUrl:'./review-signup.html'})
export class ReviewSignupPage{
  private readonly api=inject(Api);private readonly router=inject(Router);
  protected readonly available=signal(false);protected readonly checking=signal(true);protected readonly busy=signal(false);protected readonly error=signal('');
  protected readonly form=inject(FormBuilder).nonNullable.group({usuario:['',[Validators.required,Validators.pattern(/^[a-zA-Z0-9][a-zA-Z0-9._-]{2,31}$/)]],senha:['',[Validators.required,Validators.minLength(8),Validators.maxLength(128)]],confirmacao:['',Validators.required]});
  constructor(){void this.check();}
  private async check():Promise<void>{try{const opts=await this.api.get<{cadastro_demonstracao?:boolean}>('/revisao/api/auth/opcoes');this.available.set(opts.cadastro_demonstracao===true);}catch(e){this.error.set(readableError(e));}finally{this.checking.set(false);}}
  protected async submit():Promise<void>{if(!this.available()||this.form.invalid)return;const v=this.form.getRawValue();if(v.senha!==v.confirmacao){this.error.set('As senhas não coincidem.');return;}this.busy.set(true);this.error.set('');
    try{const r=await this.api.post<{usuario:string}>('/revisao/api/auth/registrar',{usuario:v.usuario.trim(),senha:v.senha});if(!r.usuario)throw new Error('O backend não confirmou a conta.');await this.router.navigate(['/entrar'],{queryParams:{usuario:r.usuario},replaceUrl:true});}
    catch(e){this.error.set(readableError(e));}finally{this.form.controls.senha.reset();this.form.controls.confirmacao.reset();this.busy.set(false);}}
}

