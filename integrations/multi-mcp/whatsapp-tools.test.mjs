import assert from 'node:assert/strict';
import test from 'node:test';
import { whatsappTools } from './whatsapp-tools.mjs';
test('WhatsApp tools use explicit read and write scopes, no arbitrary destination or template',()=>{
  assert.equal(Object.keys(whatsappTools).length,5);
  for(const spec of Object.values(whatsappTools)){
    assert.ok(['whatsapp:read','whatsapp:write'].includes(spec.scope));
    assert.equal(!!spec.write,spec.scope==='whatsapp:write');
    for(const k of Object.keys(spec.properties))assert.ok(!['empresa_id','company_id','telefone','recipient','token','template'].includes(k));
  }
  const reply=whatsappTools.whatsapp_responder;
  assert.deepEqual(reply.required,['conversa_id','ultimo_id','mensagem']);
  assert.equal(new RegExp(reply.properties.mensagem.pattern).test('Olá!\nTeste'),true);
  assert.equal(new RegExp(reply.properties.mensagem.pattern).test('x'.repeat(1501)),false);
});
