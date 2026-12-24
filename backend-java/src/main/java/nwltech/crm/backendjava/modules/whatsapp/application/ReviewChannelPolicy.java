package nwltech.crm.backendjava.modules.whatsapp.application;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import nwltech.crm.backendjava.modules.identity.domain.Account;
import nwltech.crm.backendjava.modules.identity.domain.IdentityRepository;
import java.time.Instant;
import nwltech.crm.backendjava.shared.domain.PhoneNumber;
import nwltech.crm.backendjava.shared.web.CrmException;

/** Replaces the legacy shared review channel with an explicitly authorized isolated test channel. */
@Service
@Profile({"dev","prod"})
public class ReviewChannelPolicy{
    private final MetaChannelService meta;private final ConversationService chats;private final IdentityRepository identities;
    private final boolean enabled;private final String username,waba,phone,token;private final Set<String> destinations;
    public ReviewChannelPolicy(MetaChannelService meta,ConversationService chats,IdentityRepository identities,
      @Value("${crm.review.channel-enabled:false}")boolean enabled,@Value("${crm.review.username:}")String username,
      @Value("${crm.review.waba-id:}")String waba,@Value("${crm.review.phone-id:}")String phone,
      @Value("${crm.review.access-token:}")String token,@Value("${crm.review.allowed-recipients:}")String allowed){
        this.meta=meta;this.chats=chats;this.identities=identities;this.enabled=enabled;this.username=username.strip().toLowerCase(Locale.ROOT);this.waba=waba;this.phone=phone;this.token=token;
        Set<String> parsed=new LinkedHashSet<>();for(String value:allowed.split(",")){String key=PhoneNumber.canonical(value);if(key!=null)parsed.add(key);}this.destinations=Set.copyOf(parsed);
    }
    public boolean available(Account a){
        return enabled&&"reviewer".equals(a.role())&&!username.isBlank()&&username.equals(a.email().toLowerCase(Locale.ROOT))
            &&waba.matches("[0-9]{5,32}")&&phone.matches("[0-9]{5,32}")&&!token.isBlank()&&!destinations.isEmpty();
    }
    public boolean provisioned(Account a){
        if(!available(a))return false;
        var channel=meta.channel(a.companyId(),false);
        return waba.equals(channel.waba())&&phone.equals(channel.phone())&&!channel.token().isBlank();
    }
    public void provision(Account a){
        if(!available(a))throw CrmException.forbidden();
        if(!provisioned(a))meta.save(a.companyId(),waba,phone,token,false);
    }
    public void require(Account a){if(!provisioned(a))throw CrmException.forbidden();}
    public boolean webhookConfigured(){return enabled&&!username.isBlank()&&waba.matches("[0-9]{5,32}")&&phone.matches("[0-9]{5,32}")&&!token.isBlank()&&!destinations.isEmpty();}
    public boolean matchesReviewNumber(String eventWaba,String eventPhone){return !waba.isBlank()&&!phone.isBlank()&&waba.equals(eventWaba)&&phone.equals(eventPhone);}
    public boolean isReviewChannel(String eventWaba,String eventPhone){return webhookConfigured()&&matchesReviewNumber(eventWaba,eventPhone);}
    public boolean ownsReviewCompany(String company){
        return webhookConfigured()&&identities.findByEmail(username)
            .filter(user->user.usableAt(Instant.now().getEpochSecond()))
            .map(user->"reviewer".equals(user.account().role())&&company.equals(user.account().companyId())).orElse(false);
    }
    public boolean acceptsIncoming(String eventWaba,String eventPhone,String contact){
        if(waba.isBlank()||phone.isBlank()||!waba.equals(eventWaba)||!phone.equals(eventPhone))return true;
        String canonical=PhoneNumber.canonical(contact);return enabled&&canonical!=null&&destinations.contains(canonical);
    }
    public void requireRecipient(Account a,Map<String,Object> body){
        require(a);String conversation=Objects.toString(body.get("conversa_id"),""),destination=Objects.toString(body.get("telefone"),"");
        if(!conversation.isBlank())destination=Objects.toString(chats.detail(a.companyId(),conversation).get("telefone"),"");
        String normalized=PhoneNumber.canonical(destination);
        if(normalized==null||!destinations.contains(normalized))throw CrmException.forbidden();
    }
}


