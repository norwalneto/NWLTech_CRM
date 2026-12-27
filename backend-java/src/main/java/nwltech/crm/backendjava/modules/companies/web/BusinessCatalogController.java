package nwltech.crm.backendjava.modules.companies.web;

import java.util.Set;
import jakarta.servlet.http.HttpServletRequest;
import nwltech.crm.backendjava.modules.companies.application.BusinessCatalogService;
import nwltech.crm.backendjava.modules.companies.domain.BusinessCatalog;
import nwltech.crm.backendjava.modules.identity.infrastructure.RequestIdentity;
import nwltech.crm.backendjava.shared.web.CrmException;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/empresa/perfil-comercial")
@Profile({"dev","prod"})
public class BusinessCatalogController {
    private final RequestIdentity auth;
    private final BusinessCatalogService catalog;
    public BusinessCatalogController(RequestIdentity auth,BusinessCatalogService catalog){this.auth=auth;this.catalog=catalog;}
    @GetMapping public BusinessCatalog get(HttpServletRequest request){
        return catalog.get(auth.require(request).companyId());
    }
    @PutMapping public BusinessCatalog put(HttpServletRequest request,@RequestBody BusinessCatalog body){
        var account=auth.require(request);
        if(!Set.of("master","owner").contains(account.role()))throw CrmException.forbidden();
        return catalog.save(account.companyId(),body);
    }
}
