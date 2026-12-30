import test from 'node:test';
import assert from 'node:assert/strict';
import {businessTools} from './business-tools.mjs';
test('business tools use only explicit operation names and isolated read/write scopes',()=>{
  const reads=['painel_crm','listar_leads','consultar_lead','listar_tarefas','consultar_tarefa','consultar_perfil_empresa','consultar_perfil_comercial'];
  const writes=['criar_lead','atualizar_lead','mover_lead','criar_tarefa','atualizar_status_tarefa','atualizar_perfil_empresa','atualizar_perfil_comercial'];
  assert.deepEqual(Object.keys(businessTools).sort(),[...reads,...writes].sort());
  for(const key of reads){assert.equal(businessTools[key].scope,'crm:read');assert.equal(businessTools[key].op,key);assert.ok(!businessTools[key].write);}
  for(const key of writes){assert.equal(businessTools[key].scope,'crm:write');assert.equal(businessTools[key].op,key);assert.equal(businessTools[key].write,true);}
});
test('schemas do not accept tenant overrides, secrets or arbitrary financial/catalog replacement',()=>{
  for(const tool of Object.values(businessTools)){
    assert.ok(tool.required.every(key=>Object.hasOwn(tool.properties,key)));
    for(const property of Object.keys(tool.properties))assert.ok(!/tenant|company|empresa_id|token|password|senha|documento|pagamento|preco|credencial/i.test(property),property);
  }
  assert.deepEqual(businessTools.criar_tarefa.required,['titulo','chave_requisicao']);
  assert.deepEqual(businessTools.atualizar_perfil_comercial.required,['versao']);
  assert.equal(businessTools.listar_leads.properties.limite.maximum,50);
});
