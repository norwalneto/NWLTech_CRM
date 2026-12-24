package nwltech.crm.backendjava.modules.search.web;
import java.util.Map;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import nwltech.crm.backendjava.modules.identity.infrastructure.RequestIdentity;
import nwltech.crm.backendjava.modules.search.application.SearchService;
import nwltech.crm.backendjava.modules.search.domain.SearchCriteria;
@RestController
@Profile({"dev","prod"})
public class SearchController{
    private final RequestIdentity auth;private final SearchService useCase;
    public SearchController(RequestIdentity auth,SearchService useCase){this.auth=auth;this.useCase=useCase;}
    @PostMapping("/api/buscar") Object search(HttpServletRequest req,@RequestBody Map<String,Object> body){return useCase.execute(auth.require(req),SearchCriteria.from(body));}
}



