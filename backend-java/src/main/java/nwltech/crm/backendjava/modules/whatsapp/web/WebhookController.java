package nwltech.crm.backendjava.modules.whatsapp.web;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import nwltech.crm.backendjava.modules.whatsapp.application.WebhookService;
@RestController
@Profile({"dev","prod"})
public class WebhookController{
    private final WebhookService useCase;
    public WebhookController(WebhookService useCase){this.useCase=useCase;}
    @GetMapping({"/webhook","/api/webhook/whatsapp","/api/webhook/whatsapp/empresas","/api/webhooks/whatsapp/empresas","/api/webhook/whatsapp/{conta_id}"})
    ResponseEntity<String> verify(@RequestParam(name="hub.mode",required=false)String mode,@RequestParam(name="hub.verify_token",required=false)String token,@RequestParam(name="hub.challenge",required=false)String challenge){
        return ResponseEntity.ok().contentType(MediaType.TEXT_PLAIN).body(useCase.challenge(mode,token,challenge));
    }
    @GetMapping("/revisao/webhook")
    ResponseEntity<String> verifyReview(@RequestParam(name="hub.mode",required=false)String mode,@RequestParam(name="hub.verify_token",required=false)String token,@RequestParam(name="hub.challenge",required=false)String challenge){
        return ResponseEntity.ok().contentType(MediaType.TEXT_PLAIN).body(useCase.reviewChallenge(mode,token,challenge));
    }
    @PostMapping("/revisao/webhook")
    Object receiveReview(@RequestHeader(name="X-Hub-Signature-256",required=false)String signature,@RequestBody byte[] body){
        useCase.receiveReview(signature,body);return Map.of("ok",true,"status","recebido");
    }
    @PostMapping({"/webhook","/api/webhook/whatsapp","/api/webhook/whatsapp/empresas","/api/webhooks/whatsapp/empresas","/api/webhook/whatsapp/{conta_id}"})
    Object receive(@RequestHeader(name="X-Hub-Signature-256",required=false)String signature,@RequestBody byte[] body){
        useCase.receive(signature,body);return Map.of("ok",true,"status","recebido");
    }
}

