package nwltech.crm.backendjava.modules.dot.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Locale;
import nwltech.crm.backendjava.modules.identity.domain.IdentityRepository;
import nwltech.crm.backendjava.modules.identity.domain.Account;
import nwltech.crm.backendjava.shared.web.CrmException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile({"dev","prod"})
public class DotAccess {
    private final IdentityRepository users;
    private final String token,email,testConversation;
    private final long testMessage,testMinEpoch,cutoffEpoch;
    private final boolean enabled,send;
    private volatile boolean active=false;
    private volatile long startAfter=0;
    private long sent=0,lastSent=0;
    public DotAccess(IdentityRepository users,
        @Value("${crm.dot.enabled:false}") boolean enabled,
        @Value("${crm.dot.token:}") String token,
        @Value("${crm.dot.master-email:}") String email,
        @Value("${crm.dot.send-enabled:false}") boolean send,
        @Value("${crm.dot.test-conversation:}") String testConversation,
        @Value("${crm.dot.test-message:0}") long testMessage,
        @Value("${crm.dot.test-min-epoch:0}") long testMinEpoch,
        @Value("${crm.dot.cutoff-epoch:0}") long cutoffEpoch) {
        this.users=users; this.enabled=enabled;
        this.token=token; this.email=email.strip().toLowerCase(Locale.ROOT);
        this.send=send;this.testConversation=testConversation.strip();this.testMessage=testMessage;this.testMinEpoch=testMinEpoch;this.cutoffEpoch=Math.max(0,cutoffEpoch);this.startAfter=this.cutoffEpoch;
    }
    public boolean configured(){return enabled&&token.length()>=43&&!email.isBlank();}
    public String company(String supplied) {
        if(!configured()||supplied==null||supplied.length()!=token.length()
            ||!MessageDigest.isEqual(token.getBytes(StandardCharsets.UTF_8),supplied.getBytes(StandardCharsets.UTF_8)))
            throw CrmException.unauthorized();
        return users.findByEmail(email).filter(u->u.account().master()&&u.usableAt(Instant.now().getEpochSecond()))
            .orElseThrow(CrmException::forbidden).account().companyId();
    }
    public void requireMaster(Account account){if(!account.master()||(!email.isBlank()&&!account.email().equalsIgnoreCase(email)))throw CrmException.forbidden();}
    public synchronized void toggle(boolean value){
        if(value&&!configured())throw CrmException.conflict("MCP ainda não provisionado.");
        if(value&&!active){if(startAfter==0)startAfter=Instant.now().getEpochSecond()+1;sent=0;lastSent=0;}
        active=value;
    }
    public boolean active(){return configured()&&active;}
    public boolean activeForCompany(String company){
        if(!active()||company==null)return false;
        return users.findByEmail(email).filter(u->u.account().master()&&u.usableAt(Instant.now().getEpochSecond()))
            .map(u->company.equals(u.account().companyId())).orElse(false);
    }
    public boolean canSend(){ return active()&&send&&(cutoffEpoch>0||testMode()&&testMinEpoch>0); }
    public long startAfter(){ return startAfter; }
    public synchronized void recordSent(){sent++;lastSent=Instant.now().getEpochSecond();}
    public synchronized long sent(){return sent;}
    public synchronized long lastSent(){return lastSent;}
    public boolean testMode(){return !testConversation.isBlank()||testMessage>0||testMinEpoch>0;}
    public boolean eligibleMessage(String conversation,long message,long receivedAt){
        if(testMode())return !testConversation.isBlank()&&testConversation.equals(conversation)&&message>0&&(testMessage==0||message==testMessage)&&testMinEpoch>0&&receivedAt>=testMinEpoch;
        return cutoffEpoch>0&&receivedAt>=cutoffEpoch;
    }
    public void requireActive(){if(!active())throw CrmException.conflict("MCP desativado pelo proprietário.");}
    public void requireSend(){ if(!canSend())throw CrmException.forbidden(); }
}
