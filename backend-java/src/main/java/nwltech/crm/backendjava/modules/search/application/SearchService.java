package nwltech.crm.backendjava.modules.search.application;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import nwltech.crm.backendjava.modules.identity.domain.Account;
import nwltech.crm.backendjava.modules.leads.application.LeadService;
import nwltech.crm.backendjava.modules.search.domain.*;
import nwltech.crm.backendjava.shared.web.CrmException;
import nwltech.crm.backendjava.shared.domain.DomainValidationException;
@Service
@Profile({"dev","prod"})
public class SearchService{
    private final LeadService leads;private final SearchProvider provider;private final boolean enabled;
    public SearchService(LeadService leads,SearchProvider provider,@Value("${crm.search.enabled:false}")boolean enabled){this.leads=leads;this.provider=provider;this.enabled=enabled;}
    public boolean enabled(){return enabled;}
    public Map<String,Object> execute(Account account,SearchCriteria criteria){
        if(!account.master())throw CrmException.forbidden();
        if(!enabled)throw new CrmException(HttpStatus.CONFLICT,"Buscador pago desabilitado no perfil local.");
        // Read storage readiness before incurring external cost.
        leads.list(account.companyId(),null,null,null,false);
        var result=provider.search(criteria);int saved=0,duplicates=0,invalid=0;
        if(result.get("leads") instanceof List<?> rows)for(Object item:rows){
            if(!(item instanceof Map<?,?> raw)){invalid++;continue;}
            Map<String,Object> lead=new HashMap<>();raw.forEach((k,v)->{if(k instanceof String s)lead.put(s,v);});
            try{leads.importLead(account.companyId(),lead);saved++;}catch( CrmException e){if(e.status().value()==409)duplicates++;else throw e;}catch(DomainValidationException e){invalid++;}
        }
        Object city=result.get("coordenadas_cidade");String resolved=city instanceof Map<?,?> m?Objects.toString(m.get("endereco_formatado"),""):"";
        Map<String,Object> view=new LinkedHashMap<>();view.put("sucesso",true);view.put("cidade_resolvida",resolved);view.put("encontrados_na_busca",result.getOrDefault("total_encontrados",saved+duplicates+invalid));
        view.put("novos_salvos",saved);view.put("duplicados_ignorados",duplicates);view.put("invalidos_ignorados",invalid);view.put("raio_aplicado",result.getOrDefault("raio_aplicado",false));
        view.put("leads",leads.list(account.companyId(),null,null,null,false));return view;
    }
}


