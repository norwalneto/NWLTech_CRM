import {Component, computed, inject, signal} from '@angular/core';
import {RouterLink} from '@angular/router';
import {Api, Lead, Panel, Insight, Task, arrayFrom, readableError} from '../core/api';
import {Icon} from '../core/icon';
export const STAGES=[{key:'NOVO',label:'Novos',color:'blue'},{key:'PENDENTE',label:'Pendentes',color:'amber'},{key:'CONTATO',label:'Em contato',color:'cyan'},{key:'FECHADO',label:'Fechados',color:'green'},{key:'PERDIDO',label:'Perdidos',color:'red'}] as const;
@Component({imports:[RouterLink,Icon],templateUrl:'./overview.html'})
export class OverviewPage{
  private readonly api=inject(Api);
  protected readonly panel=signal<Panel|null>(null);protected readonly panelError=signal('');
  protected readonly insights=signal<Insight[]|null>(null);protected readonly insightError=signal('');
  protected readonly tasks=signal<Task[]|null>(null);protected readonly tasksError=signal('');
  protected readonly leads=signal<Lead[]|null>(null);protected readonly leadError=signal('');
  protected readonly busy=signal(false);
  protected readonly stages=STAGES;
  protected readonly recent=computed(()=>this.leads()?.slice(0,4)??[]);
  protected readonly won=computed(()=>this.leads()?.filter(l=>l.status_kanban==='FECHADO').slice(0,4)??[]);
  protected readonly pending=computed(()=>this.tasks()?.filter(t=>t.status==='ABERTA').slice(0,4)??[]);
  constructor(){void this.load();}
  private async fetch<T>(path:string,ok:(value:T)=>void,fail:(message:string)=>void):Promise<void>{
    try{ok(await this.api.get<T>(path));fail('');}catch(e){fail(readableError(e));}
  }
  protected async load():Promise<void>{
    this.busy.set(true);
    await Promise.all([
      this.fetch<Panel>('/api/painel',p=>this.panel.set(p),e=>this.panelError.set(e)),
      this.fetch<unknown>('/api/ia/insights',r=>this.insights.set(arrayFrom<Insight>(r,'insights')),e=>this.insightError.set(e)),
      this.fetch<unknown>('/api/tarefas',r=>this.tasks.set(arrayFrom<Task>(r,'tarefas')),e=>this.tasksError.set(e)),
      this.fetch<unknown>('/api/leads',r=>this.leads.set(arrayFrom<Lead>(r,'leads')),e=>this.leadError.set(e))
    ]);this.busy.set(false);
  }
  protected percent(value:number):number{const total=this.panel()?.total??0;return total?Math.max(0,Math.min(100,100*value/total)):0;}
  protected stageLabel(key:string):string{return STAGES.find(s=>s.key===key)?.label??key;}
  protected formatRate(value:number):string{return new Intl.NumberFormat('pt-BR',{maximumFractionDigits:1}).format(value)+'%';}
  protected initials(name:string):string{return name.trim().split(/\s+/).slice(0,2).map(n=>n[0]).join('').toUpperCase();}
}


