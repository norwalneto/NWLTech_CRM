package nwltech.crm.backendjava.modules.identity.web;
import java.util.Map;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import nwltech.crm.backendjava.modules.identity.application.OtpService;
@RestController
@RequestMapping({"/api/auth","/revisao/api/auth"})
@Profile({"dev","prod"})
public class OtpController{
    private final OtpService codes;
    public OtpController(OtpService codes){this.codes=codes;}
    @GetMapping("/opcoes") Object options(){return codes.options();}
    @PostMapping("/codigo") @ResponseStatus(HttpStatus.ACCEPTED) Object issue(HttpServletRequest req,@RequestBody Map<String,String> in){return codes.issue(req.getRemoteAddr(),in.get("email"),in.get("finalidade"));}
    @PostMapping("/confirmar") Object confirm(HttpServletRequest req,@RequestBody Map<String,String> in){return codes.confirm(req.getRemoteAddr(),in.get("email"),in.get("finalidade"),in.get("codigo"),in.get("senha"));}
}

