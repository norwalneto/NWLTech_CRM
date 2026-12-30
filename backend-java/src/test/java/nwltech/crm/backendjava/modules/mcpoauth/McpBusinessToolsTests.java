package nwltech.crm.backendjava.modules.mcpoauth;

import java.util.*;
import nwltech.crm.backendjava.modules.companies.application.BusinessCatalogService;
import nwltech.crm.backendjava.modules.companies.domain.BusinessCatalog;
import nwltech.crm.backendjava.modules.identity.application.AuthService;
import nwltech.crm.backendjava.modules.mcpoauth.application.McpBusinessTools;
import nwltech.crm.backendjava.shared.web.CrmException;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:mcp_business_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","crm.master.email=","crm.master.password="})
@ActiveProfiles("dev")
class McpBusinessToolsTests {
    @Autowired McpBusinessTools tools;
    @Autowired AuthService auth;
    @Autowired BusinessCatalogService catalogs;
    private String tenant(){return auth.createAccount(UUID.randomUUID()+"@example.invalid","password-fictitious-123!","owner","Empresa fictícia").companyId();}
    @SuppressWarnings("unchecked") private static Map<String,Object> object(Object o){return (Map<String,Object>)o;}
    @SuppressWarnings("unchecked") private static List<Map<String,Object>> rows(Object o,String key){return (List<Map<String,Object>>)object(o).get(key);}
    private Map<String,Object> call(String company,String op,Map<String,Object> args){return object(tools.execute(company,op,args));}
    private static String id(Map<String,Object> row){return (String)row.get("id");}

    @Test void whitelistScopesAndRejectUnsupportedOperations(){
        for(String name:List.of("painel_crm","listar_leads","consultar_lead","listar_tarefas","consultar_tarefa","consultar_perfil_empresa","consultar_perfil_comercial"))assertEquals("crm:read",McpBusinessTools.scopeFor(name));
        for(String name:List.of("criar_lead","atualizar_lead","mover_lead","criar_tarefa","atualizar_status_tarefa","atualizar_perfil_empresa","atualizar_perfil_comercial"))assertEquals("crm:write",McpBusinessTools.scopeFor(name));
        for(String name:List.of("excluir_lead","status","admin","revelar_token","sql","http","enviar_msg"))assertNull(McpBusinessTools.scopeFor(name));
        assertNull(McpBusinessTools.scopeFor(null));assertThrows(CrmException.class,()->tools.execute("tenant","sql",Map.of()));
    }

    @Test void leadsAndPipelineAreTenantBoundAndValidateFields(){
        String a=tenant(),b=tenant();
        Map<String,Object> lead=object(call(a,"criar_lead",Map.of("nome","Contato fictício","cidade","Recife","observacoes","Dados fictícios")).get("lead"));
        String leadId=id(lead);assertNotNull(leadId);
        assertEquals("Contato fictício",call(a,"consultar_lead",Map.of("id",leadId)).get("nome"));
        assertEquals("Dados fictícios",call(a,"consultar_lead",Map.of("id",leadId)).get("observacoes"));
        assertThrows(CrmException.class,()->call(b,"consultar_lead",Map.of("id",leadId)));
        assertThrows(CrmException.class,()->call(b,"atualizar_lead",Map.of("id",leadId,"nome","Outro")));
        assertThrows(CrmException.class,()->call(b,"mover_lead",Map.of("id",leadId,"status_kanban","CONTATO")));
        assertTrue(rows(call(b,"listar_leads",Map.of()),"leads").isEmpty());
        assertEquals(1,rows(call(a,"listar_leads",Map.of("cidade","Recife","limite",1)),"leads").size());
        assertFalse(rows(call(a,"listar_leads",Map.of()),"leads").getFirst().containsKey("observacoes"));
        assertThrows(CrmException.class,()->call(a,"listar_leads",Map.of("company",b)));
        assertThrows(CrmException.class,()->call(a,"listar_leads",Map.of("limite",51)));
        assertThrows(CrmException.class,()->call(a,"criar_lead",Map.of("nome","A","company_id",b)));
        assertThrows(CrmException.class,()->call(a,"atualizar_lead",Map.of("id",leadId,"nome",42)));
        assertThrows(CrmException.class,()->call(a,"atualizar_lead",Map.of("id",leadId,"status_kanban","FECHADO")));
        assertEquals("Novo nome",object(call(a,"atualizar_lead",Map.of("id",leadId,"nome","Novo nome")).get("lead")).get("nome"));
        assertEquals("CONTATO",object(call(a,"mover_lead",Map.of("id",leadId,"status_kanban","CONTATO")).get("lead")).get("status_kanban"));
        assertEquals(1,((Number)call(a,"painel_crm",Map.of()).get("total")).intValue());
    }

    @Test void taskWritesAreTenantBoundAndCreationIsRetrySafe(){
        String a=tenant(),b=tenant();
        String leadId=id(object(call(a,"criar_lead",Map.of("nome","Lead para tarefa")).get("lead")));
        var create=Map.<String,Object>of("titulo","Preparar diagnóstico","descricao","Apenas estudo","lead_id",leadId,"chave_requisicao",UUID.randomUUID().toString(),"vence_em","2027-01-03T12:00:00Z");
        assertThrows(CrmException.class,()->call(b,"criar_tarefa",create));
        call(a,"criar_tarefa",create);call(a,"criar_tarefa",create);
        var summary=rows(call(a,"listar_tarefas",Map.of()),"tarefas");
        assertEquals(1,summary.size());assertFalse(summary.getFirst().containsKey("descricao"));
        String taskId=id(summary.getFirst());
        assertEquals("Apenas estudo",call(a,"consultar_tarefa",Map.of("id",taskId)).get("descricao"));
        assertThrows(CrmException.class,()->call(b,"consultar_tarefa",Map.of("id",taskId)));
        assertThrows(CrmException.class,()->call(b,"atualizar_status_tarefa",Map.of("id",taskId,"status","CONCLUIDA")));
        assertThrows(CrmException.class,()->call(a,"atualizar_status_tarefa",Map.of("id",taskId,"status","DELETAR")));
        assertEquals("CONCLUIDA",object(call(a,"atualizar_status_tarefa",Map.of("id",taskId,"status","CONCLUIDA")).get("tarefa")).get("status"));
        assertTrue(rows(call(a,"listar_tarefas",Map.of("status","ABERTA")),"tarefas").isEmpty());
    }

    @Test void companyAndCatalogPatchesPreserveRestrictedFields(){
        String a=tenant(),b=tenant();
        call(a,"atualizar_perfil_empresa",Map.of("nome","Minha empresa","descricao","Teste"));
        Map<String,Object> company=call(a,"consultar_perfil_empresa",Map.of());
        assertEquals("Minha empresa",company.get("nome"));assertFalse(company.containsKey("documento"));assertFalse(company.containsKey("id"));
        assertNotEquals("Minha empresa",call(b,"consultar_perfil_empresa",Map.of()).get("nome"));
        assertThrows(CrmException.class,()->call(a,"atualizar_perfil_empresa",Map.of("documento","000")));
        var item=new BusinessCatalog.Item(UUID.randomUUID().toString(),"SERVICO","Projeto","Software","","","","Teste","serviço","FIXO","123.45","SOB_CONSULTA",true,"");
        catalogs.save(a,new BusinessCatalog(0,"Software","B2B","","","Condições antigas","","",List.of(item)));
        var read=call(a,"consultar_perfil_comercial",Map.of());
        assertEquals(1L,read.get("versao"));
        assertEquals("123.45",rows(read,"itens").getFirst().get("preco"));
        assertThrows(CrmException.class,()->call(a,"atualizar_perfil_comercial",Map.of("versao",1,"pagamento","Novo")));
        assertThrows(CrmException.class,()->call(a,"atualizar_perfil_comercial",Map.of("versao",1,"itens",List.of())));
        call(a,"atualizar_perfil_comercial",Map.of("versao",1,"regioes","Pernambuco"));
        var updated=catalogs.get(a);
        assertEquals(2L,updated.versao());assertEquals("Pernambuco",updated.regioes());assertEquals("Condições antigas",updated.pagamento());
        assertEquals("123.45",updated.itens().getFirst().preco());
        assertThrows(CrmException.class,()->call(a,"atualizar_perfil_comercial",Map.of("versao",1,"regioes","Conflito")));
        assertEquals(0L,catalogs.get(b).versao());
    }
}
