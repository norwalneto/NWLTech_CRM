package nwltech.crm.backendjava.modules.mcpoauth;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import nwltech.crm.backendjava.modules.identity.domain.Account;
import nwltech.crm.backendjava.modules.mcpoauth.application.*;
import nwltech.crm.backendjava.modules.search.application.SearchService;
import nwltech.crm.backendjava.modules.search.domain.SearchCriteria;
import nwltech.crm.backendjava.shared.web.CrmException;

class McpSearchToolsTests {
    @Test void explicitMasterAndConfirmationBeforeProvider(){
        SearchService provider=mock(SearchService.class);McpSearchLedger ledger=mock(McpSearchLedger.class);
        when(provider.enabled()).thenReturn(true);
        McpSearchTools tools=new McpSearchTools(provider,ledger);
        Account master=new Account("master","company","","master"),owner=new Account("owner","company","","owner");
        String key=UUID.randomUUID().toString();
        Map<String,Object> args=new HashMap<>(Map.of("nicho","Restaurante","cidade","Recife","max_resultados",5,"chave_requisicao",key,"confirmar_custo",false));
        assertThrows(CrmException.class,()->tools.execute(owner,"buscador_executar",args));
        assertThrows(CrmException.class,()->tools.execute(master,"buscador_executar",args));
        verifyNoInteractions(ledger);verify(provider,never()).execute(any(),any());
        args.put("confirmar_custo",true);
        when(provider.execute(eq(master),any(SearchCriteria.class))).thenReturn(Map.of("encontrados_na_busca",2,"novos_salvos",1,"duplicados_ignorados",1,"invalidos_ignorados",0));
        when(ledger.status("company",key)).thenReturn(Map.of("state","CONCLUIDO"));
        assertEquals(Map.of("state","CONCLUIDO"),tools.execute(master,"buscador_executar",args));
        var order=inOrder(ledger,provider);order.verify(ledger).reserve("company",key);order.verify(provider).execute(eq(master),any(SearchCriteria.class));order.verify(ledger).complete(eq("company"),eq(key),anyMap());
        doThrow(CrmException.conflict("repete")).when(ledger).reserve("company",key);
        assertThrows(CrmException.class,()->tools.execute(master,"buscador_executar",args));
        verify(provider,times(1)).execute(any(),any());
    }
}
