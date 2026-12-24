package nwltech.crm.backendjava.modules.companies.web;
import java.util.*;
import java.io.IOException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import nwltech.crm.backendjava.modules.identity.infrastructure.RequestIdentity;
import nwltech.crm.backendjava.modules.companies.application.CompanyProfileService;
import nwltech.crm.backendjava.shared.web.CrmException;
@RestController
@RequestMapping("/api/empresa")
@Profile({"dev","prod"})
public class CompanyProfileController{
    private final RequestIdentity auth;private final CompanyProfileService profiles;
    public CompanyProfileController(RequestIdentity auth,CompanyProfileService profiles){this.auth=auth;this.profiles=profiles;}
    private String edit(HttpServletRequest req){var a=auth.require(req);if(!Set.of("master","owner").contains(a.role()))throw CrmException.forbidden();return a.companyId();}
    @GetMapping Object profile(HttpServletRequest req){return profiles.view(auth.require(req).companyId());}
    @PutMapping Object update(HttpServletRequest req,@RequestBody Map<String,String> in){return profiles.update(edit(req),in);}
    @GetMapping("/logo") ResponseEntity<byte[]> logo(HttpServletRequest req){var logo=profiles.logo(auth.require(req).companyId());return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(logo.mime())).body(logo.bytes());}
    @PostMapping(path="/logo",consumes=MediaType.APPLICATION_OCTET_STREAM_VALUE) Object upload(HttpServletRequest req,@RequestHeader("X-CRM-Logo-Mime")String mime)throws IOException{
        String id=edit(req);profiles.saveLogo(id,mime,req.getInputStream().readNBytes(524289));return profiles.view(id);
    }
    @DeleteMapping("/logo") Object remove(HttpServletRequest req){String id=edit(req);profiles.removeLogo(id);return profiles.view(id);}
}



