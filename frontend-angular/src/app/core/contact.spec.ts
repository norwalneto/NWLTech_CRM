import {canonicalPhone,matchesContact,phoneEquivalent,safeWebsite} from './contact';
import {templateBody} from './whatsapp-template';
describe('compatibilidade dos contatos e modelos',()=>{
  it('normaliza DDI e a variante brasileira de celular como o domínio Java',()=>{expect(canonicalPhone('81 98765-4321')).toBe('5581987654321');expect(phoneEquivalent('81 98765-4321','+55 81 8765-4321')).toBe(true);expect(canonicalPhone('12')).toBeNull();});
  it('busca sem acento e por telefone formatado',()=>{expect(matchesContact('joao',['João Silva'],[])).toBe(true);expect(matchesContact('98765-4321',[],['(81) 98765-4321'])).toBe(true);expect(matchesContact('clinica',['Dentista'],[])).toBe(false);});
  it('não permite criar link de site javascript e extrai o corpo Meta',()=>{expect(safeWebsite('javascript:alert(1)')).toBeNull();expect(templateBody({name:'teste',language:'pt_BR',status:'APPROVED',components:[{type:'BODY',text:'Olá!'}]})).toBe('Olá!');});
});

