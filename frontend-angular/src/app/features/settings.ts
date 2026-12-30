import {Component,computed,inject,signal} from '@angular/core';
import {ReactiveFormsModule,FormBuilder,Validators} from '@angular/forms';
import {Router,RouterLink} from '@angular/router';
import {Api,Company,RecordValue,Session,readableError} from '../core/api';
import {Icon} from '../core/icon';
import {CompanyProfile} from '../core/company-profile';
import {BusinessCatalogPage} from './business-catalog';
import {McpInboundPage} from './mcp-inbound';
import {McpOutboundPage} from './mcp-outbound';
interface WhatsAppConfig {sucesso:boolean;webhook:string;phone_number_id:string;waba_id:string;configurados?:Record<string,boolean>;do_ambiente?:string[];canal_ativo?:string;coexistencia?:{disponivel:boolean;conectado:boolean;vinculado:boolean;autorizado:boolean;telefone?:string;nome_verificado?:string};integracao_real_habilitada:boolean;conectado:boolean;recebimento_ativo?:boolean;canal_revisao_disponivel?:boolean;canal_revisao_provisionado?:boolean;}
@Component({imports:[ReactiveFormsModule,RouterLink,Icon,BusinessCatalogPage,McpInboundPage,McpOutboundPage],templateUrl:'./settings.html'})
export class SettingsPage{
  private readonly api=inject(Api);private readonly session=inject(Session);private readonly router=inject(Router);private readonly fb=inject(FormBuilder);
  protected readonly master=this.session.master;protected readonly reviewer=computed(()=>this.session.account()?.revisao===true);protected readonly canEditCompany=computed(()=>!this.reviewer()&&['admin','owner','empresa'].includes(this.session.account()?.papel??''));protected readonly canManageMcp=computed(()=>!this.reviewer()&&['admin','owner'].includes(this.session.account()?.papel??''));protected readonly reviewConfirm=signal(false);protected readonly profile=inject(CompanyProfile);protected readonly company=this.profile.company;protected readonly wa=signal<WhatsAppConfig|null>(null);
  protected readonly companyError=signal('');protected readonly waError=signal('');protected readonly passwordError=signal('');protected readonly status=signal('');
  protected readonly busy=signal(false);protected readonly changing=signal(false);protected readonly action=signal('');
  protected readonly companyForm=this.fb.nonNullable.group({nome:['',Validators.required],descricao:[''],website:[''],email_publico:['',Validators.email],telefone_publico:[''],cidade:[''],documento:['']});
  protected readonly logoFile=signal<File|null>(null);protected readonly logoError=signal('');protected readonly logoBusy=signal(false);protected readonly confirmRemoveLogo=signal(false);
  protected readonly waForm=this.fb.nonNullable.group({waba_id:[''],phone_number_id:[''],access_token:['']});
  protected readonly inviteEmail=this.fb.nonNullable.control('',[Validators.required,Validators.email]);protected readonly invitePath=signal('');protected readonly inviteError=signal('');protected readonly passwordForm=this.fb.nonNullable.group({senha_atual:['',Validators.required],nova_senha:['',[Validators.required,Validators.minLength(14)]],confirmacao:['',Validators.required]});
  protected readonly section=signal<'empresa'|'catalogo'|'integracoes'|'seguranca'|'equipe'>('empresa');
  protected readonly catalogOpened=signal(false);
  protected openCatalog():void{this.catalogOpened.set(true);this.section.set('catalogo');}
  constructor(){void this.load();}
  protected async load():Promise<void>{this.busy.set(true);this.companyError.set('');this.waError.set('');
    await Promise.all([this.api.get<Company>('/api/empresa').then(async c=>{this.populateCompany(c);await this.profile.accept(c);}).catch(e=>this.companyError.set(readableError(e))),
      this.api.get<WhatsAppConfig>('/api/whatsapp/config').then(w=>{this.wa.set(w);this.waForm.reset({waba_id:w.waba_id??'',phone_number_id:w.phone_number_id??'',access_token:''});}).catch(e=>this.waError.set(readableError(e)))]);this.busy.set(false);}
  private populateCompany(c:Company):void{this.companyForm.reset({nome:c.nome,descricao:c.descricao,website:c.website??'',email_publico:c.email_publico??'',telefone_publico:c.telefone_publico??'',cidade:c.cidade??'',documento:c.documento??''});}
  protected selectLogo(event:Event):void{const el=event.target as HTMLInputElement;const f=el.files?.[0];el.value='';this.logoError.set('');this.logoFile.set(null);if(!f)return;if(f.size===0||f.size>512*1024||!['image/png','image/jpeg'].includes(f.type)){this.logoError.set('Use uma imagem PNG ou JPEG de até 512 KiB.');return;}this.logoFile.set(f);}
  protected async saveLogo():Promise<void>{const file=this.logoFile();if(!file||this.logoBusy()||!this.canEditCompany())return;this.logoBusy.set(true);this.logoError.set('');this.status.set('');try{await this.api.uploadCompanyLogo(file);this.logoFile.set(null);await this.profile.load();this.status.set('Logotipo atualizado.');}catch(e){this.logoError.set(readableError(e));}finally{this.logoBusy.set(false);}}
  protected async removeLogo():Promise<void>{if(!this.confirmRemoveLogo()||this.logoBusy()||!this.canEditCompany())return;this.logoBusy.set(true);this.logoError.set('');this.status.set('');try{await this.api.delete('/api/empresa/logo');this.confirmRemoveLogo.set(false);this.logoFile.set(null);await this.profile.load();this.status.set('Logotipo removido.');}catch(e){this.logoError.set(readableError(e));}finally{this.logoBusy.set(false);}}
  protected async saveCompany():Promise<void>{if(this.companyForm.invalid||!this.company()||!this.canEditCompany())return;this.changing.set(true);this.companyError.set('');
    try{const saved=await this.api.put<Company>('/api/empresa',this.companyForm.getRawValue());this.populateCompany(saved);await this.profile.accept(saved);this.status.set('Perfil empresarial atualizado.');}catch(e){this.companyError.set(readableError(e));}finally{this.changing.set(false);}}
  protected async saveWhatsApp():Promise<void>{
    if(!this.master()||!this.wa()?.integracao_real_habilitada)return;
    this.changing.set(true);this.waError.set('');
    try{const v=this.waForm.getRawValue();await this.api.post('/api/whatsapp/config',{waba_id:v.waba_id,phone_number_id:v.phone_number_id,...(v.access_token?{access_token:v.access_token}:{})});this.status.set('Configuração local salva.');await this.load();}
    catch(e){this.waError.set(readableError(e));}finally{this.waForm.controls.access_token.reset();this.changing.set(false);}
  }
  protected async prepareReviewChannel():Promise<void>{const config=this.wa();if(!this.reviewer()||!config?.canal_revisao_disponivel||config.canal_revisao_provisionado||!this.reviewConfirm()||this.changing())return;this.reviewConfirm.set(false);this.changing.set(true);this.waError.set('');this.status.set('');try{await this.api.post('/api/whatsapp/config',{});await this.load();this.status.set(this.wa()?.canal_revisao_provisionado===true?'Canal de teste vinculado. Use somente os destinatários autorizados.':'O backend ainda não confirmou a preparação do canal.');}catch(e){this.waError.set(readableError(e));}finally{this.changing.set(false);}}
  protected async metaAction(path:'testar'|'ativar-recebimento'):Promise<void>{
    if(!this.wa()?.integracao_real_habilitada||(this.reviewer()&&!this.wa()?.canal_revisao_provisionado))return;this.changing.set(true);this.waError.set('');this.action.set('');
    try{const r=await this.api.post<RecordValue>('/api/whatsapp/config/'+path,{});if(r['sucesso']===false)throw new Error('O serviço não confirmou a ação.');const numero=r['numero'];const contact=numero&&typeof numero==='object'?numero as RecordValue:null;this.status.set(path==='testar'&&contact?'Número validado pelo serviço: '+String(contact['verified_name']??contact['display_phone_number']??'conta autorizada')+' · '+String(contact['display_phone_number']??'')+'. O recebimento depende da inscrição.':r['conectado']===true?'Serviço confirmou a solicitação. Confira o estado do canal.':'Solicitação processada; confirme o estado atualizado.');await this.load();}
    catch(e){this.waError.set(readableError(e));}finally{this.changing.set(false);}
  }
  protected async invite():Promise<void>{if(!this.master()||this.inviteEmail.invalid)return;this.changing.set(true);this.invitePath.set('');this.inviteError.set('');
    try{const r=await this.api.post<{caminho:string}>('/api/empresas/convites',{email:this.inviteEmail.value.trim()});const path=new URL(r.caminho,window.location.origin);if(path.origin!==window.location.origin)throw new Error('O backend retornou um convite fora do ambiente local.');this.invitePath.set(path.pathname+path.search+path.hash);this.inviteEmail.reset();}catch(e){this.inviteError.set(readableError(e));}finally{this.changing.set(false);}}
  protected async password():Promise<void>{if(this.passwordForm.invalid)return;this.passwordError.set('');
    const p=this.passwordForm.getRawValue();if(p.nova_senha!==p.confirmacao){this.passwordError.set('As senhas não coincidem.');return;}
    this.changing.set(true);
    try{await this.api.post('/api/auth/senha',{senha_atual:p.senha_atual,nova_senha:p.nova_senha});this.session.expire();await this.router.navigateByUrl('/entrar');}
    catch(e){this.passwordError.set(readableError(e));}finally{this.passwordForm.reset();this.changing.set(false);}
  }
}






