package nwltech.crm.backendjava.modules.companies.application;

import nwltech.crm.backendjava.modules.companies.domain.*;
import nwltech.crm.backendjava.shared.web.CrmException;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;

@Service
@Profile({"dev","prod"})
public class BusinessCatalogService {
    private final BusinessCatalogRepository repository;
    private final ObjectMapper mapper;
    public BusinessCatalogService(BusinessCatalogRepository repository,ObjectMapper mapper){this.repository=repository;this.mapper=mapper;}
    public BusinessCatalog get(String company){
        return repository.read(company).map(json->{
            try{return mapper.readValue(json,BusinessCatalog.class);}
            catch(RuntimeException e){throw new CrmException(HttpStatus.CONFLICT,"Não foi possível ler o catálogo existente. Nenhum dado foi alterado.");}
        }).orElse(BusinessCatalog.empty());
    }
    @Transactional
    public BusinessCatalog save(String company,BusinessCatalog requested){
        if(requested==null)throw CrmException.invalid("Informe o perfil comercial.");
        repository.lock(company);BusinessCatalog old=get(company);
        if(old.versao()!=requested.versao())throw CrmException.conflict("Outra edição foi salva. Atualize o catálogo antes de continuar.");
        BusinessCatalog next=requested.nextVersion(old.versao()+1);
        String json=mapper.writeValueAsString(next);
        if(json.getBytes(StandardCharsets.UTF_8).length>120000||next.customerContext().length()>131072)throw CrmException.invalid("Catálogo excede o limite de tamanho. Reduza as descrições.");
        repository.save(company,json);return next;
    }
    public String context(String company){return get(company).customerContext();}
}
