// Exclusively available after a master account separately grants the billable search scope.
const text=(description)=>({type:'string',minLength:1,maxLength:120,description});
const key={type:'string',pattern:'^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$',maxLength:36,description:'UUID único da busca; reutilize apenas para consultar seu resultado.'};
const scope='buscador:execute';
export const searchTools={
  status_buscador:{scope,op:'buscador_status',description:'Consultar se o Buscador do Google Maps/Apify está habilitado e seus limites, sem custo.',properties:{},required:[]},
  buscar_empresas:{scope,op:'buscador_executar',description:'Executar busca paga no Google Maps/Apify e importar novos leads no CRM. Somente após pedido explícito e confirmação dos critérios e custo pelo proprietário. Nunca repita busca cujo resultado não foi confirmado; consulte resultado_buscador pela chave.',write:true,openWorld:true,properties:{nicho:text('Segmento empresarial'),cidade:text('Cidade'),estado:text('Estado'),raio_km:{type:'integer',minimum:1,maximum:100,description:'Raio em km'},max_resultados:{type:'integer',minimum:1,maximum:80,description:'Máximo de resultados (pode gerar cobrança)'},apenas_sem_site:{type:'boolean',description:'Somente empresas sem site'},chave_requisicao:key,confirmar_custo:{type:'boolean',description:'True somente após confirmação explícita do proprietário para esta busca.'}},required:['nicho','max_resultados','chave_requisicao','confirmar_custo']},
  resultado_buscador:{scope,op:'buscador_resultado',description:'Consultar o resultado de uma tentativa de busca pela chave. Não executa nova busca nem consome créditos.',properties:{chave_requisicao:key},required:['chave_requisicao']}
};
