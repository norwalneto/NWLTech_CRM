package nwltech.crm.backendjava.modules.whatsapp.application;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import nwltech.crm.backendjava.modules.whatsapp.domain.*;
@Service
@Profile({"dev","prod"})
public class WebhookService{
    private final ChannelRepository channels;private final ConversationService chats;private final WebhookDecoder decoder;private final ReviewChannelPolicy review;
    public WebhookService(ChannelRepository channels,ConversationService chats,WebhookDecoder decoder,ReviewChannelPolicy review){this.channels=channels;this.chats=chats;this.decoder=decoder;this.review=review;}
    public String challenge(String mode,String token,String challenge){return decoder.verifyChallenge(mode,token,challenge);}
    public void receive(String signature,byte[] body){
        for(MetaWebhookEvent event:decoder.decode(signature,body)){
            var tenant=channels.companyFor(event.waba(),event.phoneId());if(tenant.isEmpty())continue;String company=tenant.get();
            if(event instanceof MetaWebhookEvent.Delivery d)chats.delivery(company,d.metaId(),d.status());
            else if(event instanceof MetaWebhookEvent.Chat m&&review.acceptsIncoming(m.waba(),m.phoneId(),m.contact()))chats.record(company,m.contact(),m.bsuid(),m.name(),m.metaId(),m.direction(),m.kind(),m.text(),m.instant(),m.referral(),m.echo());
        }
    }
}


