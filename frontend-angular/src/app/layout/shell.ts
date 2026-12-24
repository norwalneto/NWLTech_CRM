import { Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { Api, Session, readableError } from '../core/api';
import { Icon } from '../core/icon';
import { CompanyProfile } from '../core/company-profile';
@Component({selector:'crm-shell',imports:[RouterLink,RouterLinkActive,RouterOutlet,Icon],templateUrl:'./shell.html'})
export class Shell{
  protected readonly session=inject(Session);private readonly router=inject(Router);private readonly api=inject(Api);protected readonly profile=inject(CompanyProfile);
  protected readonly connection=signal<'checking'|'online'|'offline'>('checking');
  protected readonly user= computed(()=>this.session.account()?.email.split('@')[0]??'Conta');
  protected readonly initials=computed(()=>this.user().slice(0,2).toUpperCase());
  protected readonly error=signal('');protected readonly busy=signal(false);
  protected readonly links=computed(()=>[
    {label:'Painel',icon:'grid',url:'/painel',group:'workspace'},
    {label:'Kanban',icon:'pipeline',url:'/pipeline',group:'workspace'},
    {label:'Clientes',icon:'users',url:'/clientes',group:'workspace'},
    {label:'WhatsApp',icon:'whatsapp',url:'/atendimento',group:'workspace'},
    {label:'Agenda',icon:'check',url:'/tarefas',group:'workspace'},
    {label:'IA',icon:'spark',url:'/inteligencia',group:'admin'},
    {label:'Ajustes',icon:'settings',url:'/ajustes',group:'admin'},
    ...(this.session.master()?[{label:'Buscador',icon:'search',url:'/buscador',group:'admin'}]:[])
  ]);
  protected readonly mobileLinks=computed(()=>['/buscador','/pipeline','/clientes','/atendimento','/inteligencia','/ajustes'].flatMap(url=>this.links().filter(link=>link.url===url)));
  protected activeLabel():string{return this.links().find(l=>this.router.isActive(l.url,{paths:'exact',queryParams:'ignored',fragment:'ignored',matrixParams:'ignored'}))?.label??'Workspace';}
  constructor(){void this.profile.load();void this.api.get<{status:string;banco_local_conectado?:boolean}>('/api/status').then(r=>this.connection.set(r.status==='online'&&r.banco_local_conectado===true?'online':'offline')).catch(()=>this.connection.set('offline'));inject(DestroyRef).onDestroy(()=>this.profile.reset());}
  protected async logout():Promise<void>{
    this.busy.set(true);this.error.set('');
    try{await this.session.logout();this.profile.reset();await this.router.navigateByUrl('/entrar');}
    catch(e){this.error.set(readableError(e));}finally{this.busy.set(false);}
  }
}



