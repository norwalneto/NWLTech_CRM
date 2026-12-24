import {Component,inject,signal} from '@angular/core';
import {ReactiveFormsModule,FormBuilder,Validators} from '@angular/forms';
import {ActivatedRoute,Router,RouterLink} from '@angular/router';
import {Api,readableError} from '../core/api';
import {Icon} from '../core/icon';
@Component({imports:[ReactiveFormsModule,RouterLink,Icon],templateUrl:'./signup.html'})
export class SignupPage{
  private readonly api=inject(Api);private readonly router=inject(Router);private readonly route=inject(ActivatedRoute);
  protected readonly token=this.route.snapshot.queryParamMap.get('convite')??this.route.snapshot.queryParamMap.get('token')??this.route.snapshot.fragment??'';
  protected readonly form=inject(FormBuilder).nonNullable.group({nome_empresa:['',Validators.required],senha:['',[Validators.required,Validators.minLength(14)]],confirmacao:['',Validators.required]});
  protected readonly busy=signal(false);protected readonly error=signal('');protected readonly saved=signal(false);
  constructor(){if(this.token)window.history.replaceState(null,'','/cadastro-empresa');}
  protected async submit():Promise<void>{
    if(this.form.invalid||!this.token)return;const form=this.form.getRawValue();if(form.senha!==form.confirmacao){this.error.set('As senhas não coincidem.');return;}
    this.busy.set(true);this.error.set('');
    try{await this.api.post('/api/empresas/convites/aceitar',{convite:this.token,senha:form.senha,nome_empresa:form.nome_empresa.trim()});this.saved.set(true);this.form.reset();await this.router.navigateByUrl('/entrar');}
    catch(e){this.error.set(readableError(e));}finally{this.form.controls.senha.reset();this.form.controls.confirmacao.reset();this.busy.set(false);}
  }
}


