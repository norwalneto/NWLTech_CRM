import { Component, computed, inject, signal } from '@angular/core';
import { ReactiveFormsModule, FormBuilder, Validators, AbstractControl, ValidationErrors } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { Api, Session, readableError } from '../core/api';
import { Icon } from '../core/icon';
interface LoginOptions{cadastro?:boolean;recuperacao?:boolean;demonstracao?:boolean;cadastro_demonstracao?:boolean;}
@Component({imports:[ReactiveFormsModule,Icon,RouterLink],templateUrl:'./login.html'})
export class LoginPage{
  private readonly session=inject(Session);private readonly router=inject(Router);private readonly route=inject(ActivatedRoute);
  protected readonly options=signal<LoginOptions|null>(null);
  protected readonly allowUsername=computed(()=>this.options()?.demonstracao===true||this.options()?.cadastro_demonstracao===true);
  private readonly validateIdentifier=(control:AbstractControl):ValidationErrors|null=>{
    const v=String(control.value??'').trim();if(!v)return {required:true};
    return (this.allowUsername()&&!v.includes('@')?/^[a-zA-Z0-9][a-zA-Z0-9._-]{2,31}$/.test(v):/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(v))?null:{identifier:true};
  };
  protected readonly form=inject(FormBuilder).nonNullable.group({email:['',[this.validateIdentifier]],senha:['',[Validators.required]]});
  protected readonly busy=signal(false);protected readonly error=signal('');protected readonly showPassword=signal(false);
  constructor(){const username=this.route.snapshot.queryParamMap.get('usuario');if(username)this.form.controls.email.setValue(username);
    void inject(Api).get<LoginOptions>('/api/auth/opcoes').then(v=>{this.options.set(v);this.form.controls.email.updateValueAndValidity();}).catch(()=>{});}
  protected async submit():Promise<void>{
    if(this.form.invalid){this.form.markAllAsTouched();return;}
    this.busy.set(true);this.error.set('');
    try{const {email,senha}=this.form.getRawValue();await this.session.login(email.trim(),senha);const next=this.route.snapshot.queryParamMap.get('mcp_return');await this.router.navigateByUrl(next?.startsWith('/mcp/autorizar?')&&next.length<=6000?next:'/painel');}
    catch(e){this.error.set(readableError(e));}finally{this.form.controls.senha.reset();this.busy.set(false);}
  }
}

