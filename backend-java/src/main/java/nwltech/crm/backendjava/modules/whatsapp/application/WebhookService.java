package nwltech.crm.backendjava.modules.whatsapp.application;
import org.springframework.context.annotation.Profile;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import nwltech.crm.backendjava.shared.web.CrmException;
import nwltech.crm.backendjava.modules.whatsapp.domain.*;
@Service
@Profile({"dev","prod"})
public class WebhookService{
    private final ChannelRepository channels;private final ConversationService chats;private final WebhookDecoder decoder;private final ReviewChannelPolicy review;private final boolean webhookEnabled;
    public WebhookService(ChannelRepository channels,ConversationService chats,WebhookDecoder decoder,ReviewChannelPolicy review,@Value("${crm.whatsapp.webhook-enabled:true}")boolean webhookEnabled){this.channels=channels;this.chats=chats;this.decoder=decoder;this.review=review;this.webhookEnabled=webhookEnabled;}
    public String challenge(String mode,String token,String challenge){return decoder.verifyChallenge(mode,token,challenge);}
    public String reviewChallenge(String mode,String token,String challenge){
        if(!review.webhookConfigured())throw CrmException.notFound();
        return decoder.verifyReviewChallenge(mode,token,challenge);
    }
    public void receive(String signature,byte[] body){
        if(!webhookEnabled)throw new CrmException(HttpStatus.SERVICE_UNAVAILABLE,"Recebimento real ainda não habilitado neste ambiente.");
        process(decoder.decode(signature,body),false);
    }
    public void receiveReview(String signature,byte[] body){
        if(!review.webhookConfigured())throw CrmException.notFound();
        process(decoder.decodeReview(signature,body),true);
    }
    private void process(java.util.List<MetaWebhookEvent> events,boolean reviewOnly){
        for(MetaWebhookEvent event:events){
            if(reviewOnly&&!review.isReviewChannel(event.waba(),event.phoneId()))continue;
            var tenant=channels.companyFor(event.waba(),event.phoneId());if(tenant.isEmpty())continue;String company=tenant.get();
            if((reviewOnly||review.matchesReviewNumber(event.waba(),event.phoneId()))&&!review.ownsReviewCompany(company))continue;
            if(event instanceof MetaWebhookEvent.Delivery d)chats.delivery(company,d.metaId(),d.status());
            else if(event instanceof MetaWebhookEvent.Chat m&&review.acceptsIncoming(m.waba(),m.phoneId(),m.contact()))chats.record(company,m.contact(),m.bsuid(),m.name(),m.metaId(),m.direction(),m.kind(),m.text(),m.instant(),m.referral(),m.echo());
        }
    }
}


