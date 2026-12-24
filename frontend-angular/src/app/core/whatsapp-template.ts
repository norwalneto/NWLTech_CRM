export interface WhatsAppTemplate{
  id?:string;name:string;language:string;status:string;category?:string;corpo?:string;
  components?:{type?:string;text?:string}[];
}
export function templateBody(template:WhatsAppTemplate):string {
  return template.corpo?.trim()||template.components?.find(c=>c.type?.toUpperCase()==='BODY')?.text?.trim()||'';
}
export function templateStatus(value:string|undefined):string {
  if(!value)return 'Não informado';
  const names:Record<string,string>={APPROVED:'Aprovado',PENDING:'Pendente',REJECTED:'Rejeitado',PAUSED:'Pausado',DISABLED:'Desativado',IN_APPEAL:'Em recurso',PENDING_DELETION:'Exclusão pendente',DELETED:'Excluído',ARCHIVED:'Arquivado'};
  return names[value]??value;
}

