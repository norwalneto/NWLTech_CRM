package nwltech.crm.backendjava.modules.mcpoauth.application;

import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import nwltech.crm.backendjava.modules.identity.domain.Account;
import nwltech.crm.backendjava.modules.search.application.SearchService;
import nwltech.crm.backendjava.modules.search.domain.SearchCriteria;
import nwltech.crm.backendjava.shared.web.CrmException;

@Component
@Profile({"dev","prod"})
public class McpSearchTools {
    public static final String SCOPE="buscador:execute";
    private final SearchService search;
    private final McpSearchLedger ledger;
    public McpSearchTools(SearchService search,McpSearchLedger ledger){this.search=search;this.ledger=ledger;}
    public static boolean handles(String op){return Set.of("buscador_status","buscador_executar","buscador_resultado").contains(op);}
    private static String requestId(Object value){
        if(!(value instanceof String id)||!id.matches("(?i)[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}"))throw CrmException.invalid("Informe uma chave de requisição UUID.");
        return UUID.fromString(id).toString();
    }
    public Object execute(Account account,String op,Map<String,Object> args){
        if(!account.master())throw CrmException.forbidden();
        if("buscador_status".equals(op)){
            if(!args.isEmpty())throw CrmException.invalid("Argumentos inválidos.");
            return Map.of("habilitado",search.enabled(),"exclusivo_master",true,"consulta_paga",true,"limite_resultados",80);
        }
        if("buscador_resultado".equals(op)){
            if(!args.keySet().equals(Set.of("chave_requisicao")))throw CrmException.invalid("Argumentos inválidos.");
            return ledger.status(account.companyId(),requestId(args.get("chave_requisicao")));
        }
        if(!"buscador_executar".equals(op)||!Set.of("nicho","cidade","estado","raio_km","max_resultados","apenas_sem_site","chave_requisicao","confirmar_custo").containsAll(args.keySet()))
            throw CrmException.invalid("Argumentos inválidos.");
        if(!Boolean.TRUE.equals(args.get("confirmar_custo")))throw CrmException.invalid("Confirme com o proprietário o custo da busca antes de executar.");
        if(!search.enabled())throw CrmException.conflict("Buscador pago desabilitado neste ambiente.");
        for(String key:List.of("nicho","cidade","estado"))if(args.containsKey(key)&&!(args.get(key) instanceof String))throw CrmException.invalid("Critério inválido.");
        for(String key:List.of("raio_km","max_resultados"))if(args.containsKey(key)&&!(args.get(key) instanceof Integer))throw CrmException.invalid("Informe um número inteiro.");
        if(args.containsKey("apenas_sem_site")&&!(args.get("apenas_sem_site") instanceof Boolean))throw CrmException.invalid("Filtro inválido.");
        SearchCriteria criteria=SearchCriteria.from(args);
        String id=requestId(args.get("chave_requisicao")),company=account.companyId();
        ledger.reserve(company,id);
        try{ledger.complete(company,id,search.execute(account,criteria));return ledger.status(company,id);}
        catch(RuntimeException e){ledger.uncertain(company,id);throw CrmException.conflict("Busca não confirmada. Consulte a chave; não repita sem conferir no CRM/Apify.");}
    }
}
