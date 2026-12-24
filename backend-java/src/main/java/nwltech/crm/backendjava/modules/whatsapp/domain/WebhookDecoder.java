package nwltech.crm.backendjava.modules.whatsapp.domain;
import java.util.List;
public interface WebhookDecoder{
    String verifyChallenge(String mode,String token,String challenge);
    List<MetaWebhookEvent> decode(String signature,byte[] body);
    String verifyReviewChallenge(String mode,String token,String challenge);
    List<MetaWebhookEvent> decodeReview(String signature,byte[] body);
}

