package nwltech.crm.backendjava.modules.companies.application;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Instant;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import nwltech.crm.backendjava.modules.companies.domain.InvitationRepository;
import nwltech.crm.backendjava.modules.identity.application.AuthService;
import nwltech.crm.backendjava.modules.identity.domain.Account;
import nwltech.crm.backendjava.shared.web.CrmException;
@Service
@Profile({"dev","prod"})
public class InviteService{
    private final InvitationRepository repository;private final AuthService auth;private final SecureRandom random=new SecureRandom();
    public InviteService(InvitationRepository repository,AuthService auth){this.repository=repository;this.auth=auth;}
    private String hash(String token){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    @Transactional public Map<String,Object> invite(Account sender,String rawEmail){
        if(!sender.master())throw CrmException.forbidden();
        String email=Objects.toString(rawEmail,"").strip().toLowerCase(Locale.ROOT);
        if(email.length()>254||!email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+"))throw CrmException.invalid("E-mail inválido.");
        if(auth.emailRegistered(email))throw CrmException.conflict("Este e-mail já possui conta.");
        auth.throttle("company-invites:"+sender.id(),40);
        byte[] bytes=new byte[32];random.nextBytes(bytes);String token=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);long now=Instant.now().getEpochSecond();
        repository.replace(sender.companyId(),email,hash(token),now+172800,now);return Map.of("caminho","/cadastro-empresa#"+token);
    }
    @Transactional public Map<String,Object> accept(String token,String password,String companyName){
        if(token==null||!token.matches("[A-Za-z0-9_-]{43}"))throw invalid();
        String name=Objects.toString(companyName,"Minha empresa").strip();if(name.isBlank()||name.length()>160)throw CrmException.invalid("Nome da empresa inválido.");
        String key=hash(token);long now=Instant.now().getEpochSecond();auth.throttle("invite-accept:"+key,8);
        String email=repository.findValid(key,now).orElseThrow(this::invalid);if(!repository.consume(key,now))throw invalid();
        Account a=auth.createAccount(email,password,"owner",name);return Map.of("email",a.email(),"empresa_id",a.companyId());
    }
    private CrmException invalid(){return new CrmException(HttpStatus.GONE,"Convite inválido ou expirado.");}
}

