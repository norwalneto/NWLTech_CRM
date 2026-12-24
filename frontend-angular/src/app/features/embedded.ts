import {Component,DestroyRef,inject,signal} from '@angular/core';
import {RouterLink} from '@angular/router';
import {Api,RecordValue,Session,readableError} from '../core/api';
import {Icon} from '../core/icon';

interface Setup{tentativa:string;app_id:string;config_id:string;versao:string}
interface NumberOption{id:string;display_phone_number?:string;verified_name?:string}
interface Connection{conectado?:boolean;telefone?:string;nome_verificado?:string;tentativa_escolha?:string;numeros?:NumberOption[]}
interface MetaResponse{authResponse?:{code?:string}}
interface MetaSDK{init(config:RecordValue):void;login(callback:(response:MetaResponse)=>void,options:RecordValue):void}
interface MetaWindow extends Window{FB?:MetaSDK;fbAsyncInit?:()=>void}
interface Flow{codigo?:string;dados?:{waba_id:string;phone_number_id:string|null};enviando:boolean}
const allowedOrigins=new Set(['https://www.facebook.com','https://web.facebook.com','https://m.facebook.com','https://business.facebook.com']);
const digits=/^\d{5,32}$/;

@Component({imports:[RouterLink,Icon],templateUrl:'./embedded.html'})
export class EmbeddedPage{
  private readonly api=inject(Api);private readonly session=inject(Session);private readonly destroy=inject(DestroyRef);
  protected readonly available=signal(false);protected readonly checking=signal(true);protected readonly busy=signal(false);protected readonly ready=signal(false);protected readonly info=signal('');protected readonly error=signal('');
  protected readonly numbers=signal<NumberOption[]>([]);protected readonly selected=signal('');protected readonly connected=signal<Connection|null>(null);
  private setup:Setup|null=null;private flow:Flow|null=null;private selectionToken:string|null=null;private timer:number|undefined;private sdk:Promise<void>|undefined;private active=true;
  constructor(){
    window.addEventListener('message',this.onMetaMessage);
    this.destroy.onDestroy(()=>{this.active=false;window.removeEventListener('message',this.onMetaMessage);this.clearTimer();this.flow=null;this.setup=null;});
    void this.check();
  }
  private async check():Promise<void>{
    this.checking.set(true);this.error.set('');
    try{const config=await this.api.get<{integracao_real_habilitada?:boolean;coexistencia?:{disponivel?:boolean}}>('/api/whatsapp/config');
      this.available.set(!this.session.account()?.revisao&&config.integracao_real_habilitada===true&&config.coexistencia?.disponivel===true);
    }catch(e){this.error.set(readableError(e));}finally{this.checking.set(false);}
  }
  private clearTimer():void{if(this.timer!==undefined){window.clearTimeout(this.timer);this.timer=undefined;}}
  private failed(message:string):void{this.clearTimer();this.setup=null;this.flow=null;this.selectionToken=null;this.numbers.set([]);this.ready.set(false);this.busy.set(false);this.info.set('');this.error.set(message);}
  private loadSDK(config:Setup):Promise<void>{
    if(this.sdk)return this.sdk;const meta=window as MetaWindow;
    if(meta.FB){meta.FB.init({appId:config.app_id,autoLogAppEvents:false,xfbml:false,version:config.versao});return Promise.resolve();}
    this.sdk=new Promise<void>((resolve,reject)=>{
      const script=document.createElement('script');script.src='https://connect.facebook.net/pt_BR/sdk.js';script.async=true;
      const fail=()=>{window.clearTimeout(wait);script.remove();delete meta.fbAsyncInit;reject(new Error('O SDK da Meta não carregou.'))};
      const wait=window.setTimeout(fail,15000);
      meta.fbAsyncInit=()=>{window.clearTimeout(wait);delete meta.fbAsyncInit;try{if(!meta.FB)throw new Error('SDK indisponível.');meta.FB.init({appId:config.app_id,autoLogAppEvents:false,xfbml:false,version:config.versao});resolve();}catch(e){reject(e);}};
      script.onerror=fail;document.head.append(script);
    }).catch(e=>{this.sdk=undefined;throw e;});return this.sdk;
  }
  protected async prepare():Promise<void>{
    if(!this.available()||this.busy())return;this.busy.set(true);this.error.set('');this.info.set('Preparando autorização de teste…');
    try{const s=await this.api.post<Setup>('/api/whatsapp/incorporado/iniciar',{});
      if(!s.tentativa||!digits.test(s.app_id)||!digits.test(s.config_id)||!/^v\d{1,3}\.\d+$/.test(s.versao))throw new Error('O backend não forneceu configuração válida.');
      await this.loadSDK(s);if(!this.active)return;this.setup=s;this.ready.set(true);this.info.set('Configuração recebida. Você pode abrir a janela da Meta.');
    }catch(e){this.failed(readableError(e));}finally{this.busy.set(false);}
  }
  protected authorize():void{
    const setup=this.setup,meta=window as MetaWindow;
    if(!setup||!meta.FB||!this.available()||this.busy())return;
    const flow:Flow={enviando:false};this.flow=flow;this.busy.set(true);this.error.set('');this.info.set('Conclua a autorização na janela da Meta.');
    this.timer=window.setTimeout(()=>this.failed('A janela demorou a responder. Prepare uma nova tentativa.'),14*60000);
    try{meta.FB.login(response=>{
      if(this.flow!==flow||flow.enviando||!this.active)return;
      flow.codigo=response.authResponse?.code;if(!flow.codigo){this.failed('A autorização não foi concluída.');return;}
      this.clearTimer();this.timer=window.setTimeout(()=>this.failed('A Meta não retornou os dados da conta.'),20000);void this.finish(flow);
    },{config_id:setup.config_id,response_type:'code',override_default_response_type:true,extras:{setup:{},featureType:'whatsapp_business_app_onboarding',sessionInfoVersion:'3'}});}
    catch{this.failed('Não foi possível abrir a janela da Meta. Verifique a permissão de pop-ups.');}
  }
  private readonly onMetaMessage=(event:MessageEvent<unknown>):void=>{
    const flow=this.flow;if(!flow||flow.enviando||!allowedOrigins.has(event.origin))return;let msg:unknown=event.data;
    try{if(typeof msg==='string')msg=JSON.parse(msg);}catch{return;}
    if(!msg||typeof msg!=='object')return;const data=msg as RecordValue;
    if(data['type']!=='WA_EMBEDDED_SIGNUP')return;
    if(data['event']==='CANCEL'||data['event']==='ERROR'){this.failed('A conexão foi interrompida na Meta.');return;}
    if(data['event']!=='FINISH'&&data['event']!=='FINISH_WHATSAPP_BUSINESS_APP_ONBOARDING')return;
    const details=data['data'];if(!details||typeof details!=='object'){this.failed('A Meta não informou a conta.');return;}
    const record=details as RecordValue;const waba=String(record['waba_id']??''),phone=String(record['phone_number_id']??'');
    if(!digits.test(waba)||(phone&&!digits.test(phone))){this.failed('Identificadores da conta inválidos.');return;}
    flow.dados={waba_id:waba,phone_number_id:phone||null};void this.finish(flow);
  };
  private async finish(flow:Flow):Promise<void>{
    const setup=this.setup;if(!setup||this.flow!==flow||flow.enviando||!flow.codigo||!flow.dados)return;
    flow.enviando=true;this.clearTimer();this.info.set('Validando a autorização recebida…');
    try{const response=await this.api.post<Connection>('/api/whatsapp/incorporado/concluir',{tentativa:setup.tentativa,codigo:flow.codigo,...flow.dados});if(!this.active)return;
      this.setup=null;this.ready.set(false);if(response.tentativa_escolha&&response.numeros?.length){this.selectionToken=response.tentativa_escolha;this.numbers.set(response.numeros);this.info.set('Selecione o número de teste autorizado.');}else this.complete(response);
    }catch(e){this.failed(readableError(e));}finally{flow.codigo=undefined;this.flow=null;this.busy.set(false);}
  }
  private complete(response:Connection):void{
    if(response.conectado!==true)throw new Error('O backend não confirmou a conexão.');
    this.connected.set(response);this.selectionToken=null;this.numbers.set([]);this.info.set('Conexão confirmada pelo backend.');
  }
  protected async selectNumber():Promise<void>{
    const token=this.selectionToken,id=this.selected();if(!token||!this.numbers().some(n=>n.id===id)||this.busy())return;
    this.busy.set(true);this.error.set('');this.info.set('Validando o número selecionado…');
    try{const r=await this.api.post<Connection>('/api/whatsapp/incorporado/selecionar-numero',{tentativa:token,phone_number_id:id});this.complete(r);}
    catch(e){this.failed(readableError(e));}finally{this.busy.set(false);}
  }
}


