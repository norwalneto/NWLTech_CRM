package nwltech.crm.backendjava.modules.search.domain;
import java.util.*;
import nwltech.crm.backendjava.shared.domain.DomainValidationException;
public record SearchCriteria(String niche,String city,String state,int radiusKm,int limit,boolean withoutSite){
    public SearchCriteria {
        niche=Objects.toString(niche,"").strip();city=Objects.toString(city,"").strip();state=Objects.toString(state,"").strip();
        if(niche.isBlank()||niche.length()>120||city.length()>120||state.length()>120||(city.isBlank()&&state.isBlank()))throw new DomainValidationException("Informe nicho e cidade ou estado.");
        if(radiusKm<1||radiusKm>100||limit<1||limit>80)throw new DomainValidationException("Limites de busca inválidos.");
    }
    public static SearchCriteria from(Map<String,Object> body){
        return new SearchCriteria(Objects.toString(body.get("nicho"),""),Objects.toString(body.get("cidade"),""),Objects.toString(body.get("estado"),""),
            body.get("raio_km")instanceof Number n?n.intValue():15,body.get("max_resultados")instanceof Number n?n.intValue():20,Boolean.TRUE.equals(body.get("apenas_sem_site")));
    }
    public Map<String,Object> wire(){return Map.of("nicho",niche,"cidade",city,"estado",state,"raio_km",radiusKm,"max_resultados",limit,"apenas_sem_site",withoutSite);}
}

