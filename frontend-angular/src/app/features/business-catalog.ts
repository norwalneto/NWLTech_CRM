import {Component,computed,inject,signal} from '@angular/core';
import {ReactiveFormsModule,FormBuilder,Validators} from '@angular/forms';
import {Api,Session,readableError} from '../core/api';
import {Icon} from '../core/icon';

type Kind='SERVICO'|'PRODUTO'|'EQUIPAMENTO'|'MATERIAL'|'SOFTWARE';
type PriceMode='CONSULTA'|'FIXO'|'A_PARTIR_DE'|'NAO_INFORMAR';
type Availability='SOB_CONSULTA'|'DISPONIVEL'|'INDISPONIVEL';
interface CatalogItem {id:string;tipo:Kind;nome:string;categoria:string;marca:string;modelo:string;codigo:string;descricao:string;unidade:string;modalidade_preco:PriceMode;preco:string;disponibilidade:Availability;ativo:boolean;observacoes:string}
interface CommercialProfile {versao:number;segmento:string;publico:string;regioes:string;horarios:string;pagamento:string;garantias:string;regras:string;itens:CatalogItem[]}
const blank={segmento:'',publico:'',regioes:'',horarios:'',pagamento:'',garantias:'',regras:''};
const newItem=():Omit<CatalogItem,'id'>=>({tipo:'SERVICO',nome:'',categoria:'',marca:'',modelo:'',codigo:'',descricao:'',unidade:'',modalidade_preco:'CONSULTA',preco:'',disponibilidade:'SOB_CONSULTA',ativo:true,observacoes:''});
@Component({selector:'crm-business-catalog',imports:[ReactiveFormsModule,Icon],templateUrl:'./business-catalog.html'})
export class BusinessCatalogPage {
  private readonly api=inject(Api);private readonly fb=inject(FormBuilder);private readonly session=inject(Session);
  protected readonly canEdit=computed(()=>!this.session.account()?.revisao&&['admin','owner','empresa'].includes(this.session.account()?.papel??''));
  protected readonly profile=signal<CommercialProfile|null>(null);protected readonly items=signal<CatalogItem[]>([]);
  protected readonly loading=signal(false);protected readonly saving=signal(false);protected readonly error=signal('');protected readonly info=signal('');
  protected readonly search=signal('');protected readonly filter=signal('TODOS');protected readonly editing=signal<string|null>(null);protected readonly showEditor=signal(false);
  protected readonly pendingRemove=signal<string|null>(null);protected readonly changed=signal(false);
  protected readonly kinds:{key:Kind;label:string}[]=[{key:'SERVICO',label:'Serviços'},{key:'PRODUTO',label:'Produtos'},{key:'EQUIPAMENTO',label:'Equipamentos'},{key:'MATERIAL',label:'Materiais'},{key:'SOFTWARE',label:'Software'}];
  protected readonly form=this.fb.nonNullable.group({...blank});
  protected readonly itemForm=this.fb.nonNullable.group({...newItem(),nome:['',[Validators.required,Validators.maxLength(160)]]});
  protected readonly counts=computed(()=>this.kinds.map(k=>({...k,count:this.items().filter(i=>i.tipo===k.key).length})));
  protected readonly filtered=computed(()=>{const s=this.search().trim().toLocaleLowerCase('pt-BR');return this.items().filter(i=>(this.filter()==='TODOS'||i.tipo===this.filter())&&(!s||[i.nome,i.tipo,i.marca,i.modelo,i.categoria,i.codigo,i.descricao].join(' ').toLocaleLowerCase('pt-BR').includes(s)));});
  constructor(){this.form.valueChanges.subscribe(()=>{if(this.profile())this.changed.set(true);});void this.load();}
  protected async load(){this.loading.set(true);this.error.set('');try{this.populate(await this.api.get<CommercialProfile>('/api/empresa/perfil-comercial'));}catch(e){this.error.set(readableError(e));}finally{this.loading.set(false);}}
  private populate(p:CommercialProfile){this.profile.set(p);this.form.reset({segmento:p.segmento??'',publico:p.publico??'',regioes:p.regioes??'',horarios:p.horarios??'',pagamento:p.pagamento??'',garantias:p.garantias??'',regras:p.regras??''},{emitEvent:false});this.items.set(p.itens??[]);this.changed.set(false);this.showEditor.set(false);}
  protected kindLabel(k:Kind){return this.kinds.find(x=>x.key===k)?.label??k;}
  protected labelPrice(i:CatalogItem){return i.modalidade_preco==='FIXO'?'R$ '+i.preco:i.modalidade_preco==='A_PARTIR_DE'?'A partir de R$ '+i.preco:i.modalidade_preco==='NAO_INFORMAR'?'Não divulgar':'Sob consulta';}
  protected start(item?:CatalogItem){if(!this.canEdit())return;this.editing.set(item?.id??null);this.itemForm.reset(item??newItem());this.showEditor.set(true);this.error.set('');}
  protected commitItem(){if(!this.canEdit()||this.itemForm.invalid)return;const f=this.itemForm.getRawValue();if(!f.nome.trim()){this.error.set('Informe o nome do item.');return;}const price=f.preco.trim().replace(',','.');if(['FIXO','A_PARTIR_DE'].includes(f.modalidade_preco)&&!/^[0-9]{1,9}(\.[0-9]{1,2})?$/.test(price)){this.error.set('Informe um preço válido em reais.');return;}
    const current=this.editing();if(!current&&this.items().length>=60){this.error.set('Limite de 60 itens.');return;}
    const next:CatalogItem={...f,id:current??crypto.randomUUID(),nome:f.nome.trim(),preco:['FIXO','A_PARTIR_DE'].includes(f.modalidade_preco)?price:''};
    this.items.update(items=>current?items.map(i=>i.id===current?next:i):[...items,next]);this.changed.set(true);this.showEditor.set(false);this.error.set('');
  }
  protected remove(id:string){if(!this.canEdit()||this.pendingRemove()!==id)return;this.items.update(items=>items.filter(i=>i.id!==id));this.pendingRemove.set(null);this.changed.set(true);}
  protected async save(){const p=this.profile();if(!p||!this.canEdit()||this.saving()||!this.changed()||this.showEditor())return;this.saving.set(true);this.error.set('');this.info.set('');try{
    const saved=await this.api.put<CommercialProfile>('/api/empresa/perfil-comercial',{versao:p.versao,...this.form.getRawValue(),itens:this.items()});this.populate(saved);this.info.set('Perfil comercial salvo. Estes dados passam a complementar o contexto da IA.');
  }catch(e){this.error.set(readableError(e));}finally{this.saving.set(false);}}
}
