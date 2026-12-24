import {TestBed} from '@angular/core/testing';
import {provideRouter} from '@angular/router';
import {describe,expect,it,vi} from 'vitest';
import {Api,Lead} from '../core/api';
import {LeadsPage} from './leads';
import {STAGES} from './overview';

describe('Kanban: etapa exibida no seletor',()=>{
  it('mantém a etapa persistida em todos os cards e só salva quando o usuário muda',async()=>{
    let rows:Lead[]=STAGES.map(({key},i)=>({id:String(i+1),nome:'Lead fictício '+key,telefone:'',cidade:'',nicho:'',website:'',tem_site:false,status_kanban:key,observacoes:''}));
    const api={get:vi.fn(async()=>({leads:rows})),patch:vi.fn(async(path:string,body:{status_kanban:string})=>{
      const id=path.split('/').pop();rows=rows.map(row=>row.id===id?{...row,status_kanban:body.status_kanban}:row);
      return {sucesso:true};
    })};
    await TestBed.configureTestingModule({imports:[LeadsPage],providers:[provideRouter([]),{provide:Api,useValue:api}]}).compileComponents();
    const fixture=TestBed.createComponent(LeadsPage);fixture.detectChanges();await fixture.whenStable();fixture.detectChanges();await fixture.whenStable();
    const root:HTMLElement=fixture.nativeElement;
    for(const row of rows){
      const select=root.querySelector<HTMLSelectElement>('#stage-'+row.id)!;
      expect(select).toBeTruthy();expect(select.value).toBe(row.status_kanban);
      expect(select.selectedOptions[0].textContent?.trim()).toBe(STAGES.find(stage=>stage.key===row.status_kanban)?.label);
    }
    expect(api.patch).not.toHaveBeenCalled();
    const row=rows.find(x=>x.status_kanban==='PENDENTE')!;
    const select=root.querySelector<HTMLSelectElement>('#stage-'+row.id)!;
    select.value='FECHADO';select.dispatchEvent(new Event('change',{bubbles:true}));
    await fixture.whenStable();fixture.detectChanges();await fixture.whenStable();
    expect(api.patch).toHaveBeenCalledTimes(1);
    expect(api.patch).toHaveBeenCalledWith('/api/leads/'+row.id,{status_kanban:'FECHADO'});
    const moved=root.querySelector<HTMLSelectElement>('#stage-'+row.id)!;
    expect(moved.value).toBe('FECHADO');expect(moved.closest('.kanban-column')?.querySelector('h2')?.textContent).toContain('Fechados');
    fixture.destroy();
  });
});
