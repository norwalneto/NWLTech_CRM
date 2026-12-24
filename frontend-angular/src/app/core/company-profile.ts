import {Injectable,inject,signal} from '@angular/core';
import {Api,Company,Session} from './api';

/** Perfil e logotipo do workspace atual; nunca persiste dados no navegador. */
@Injectable({providedIn:'root'})
export class CompanyProfile {
  private readonly api=inject(Api);private readonly session=inject(Session);
  readonly company=signal<Company|null>(null);
  readonly logoUrl=signal<string|null>(null);
  readonly logoUnavailable=signal(false);
  private revision=0;
  private clearLogo():void {
    const old=this.logoUrl();if(old)URL.revokeObjectURL(old);this.logoUrl.set(null);
  }
  reset():void{++this.revision;this.company.set(null);this.logoUnavailable.set(false);this.clearLogo();}
  async load():Promise<void>{
    const rev=++this.revision;const account=this.session.account()?.id;
    if(!account){this.reset();return;}
    try{const c=await this.api.get<Company>('/api/empresa');if(rev===this.revision&&this.session.account()?.id===account)await this.accept(c);}
    catch{if(rev===this.revision)this.reset();}
  }
  async accept(company:Company):Promise<void>{
    if(this.session.account()?.empresa_id!==company.id){this.reset();return;}
    const rev=++this.revision;this.company.set(company);this.clearLogo();this.logoUnavailable.set(false);
    if(!company.tem_logo)return;
    try{
      const blob=await this.api.getCompanyLogo();
      if(rev!==this.revision)return;
      if(blob.size===0||blob.size>512*1024||!['image/png','image/jpeg'].includes(blob.type))throw new Error('Formato de logotipo inválido.');
      this.logoUrl.set(URL.createObjectURL(blob));
    }catch{if(rev===this.revision)this.logoUnavailable.set(true);}
  }
  imageFailed():void{this.clearLogo();this.logoUnavailable.set(true);}
}

