package nwltech.crm.backendjava.modules.identity.application;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Instant;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import nwltech.crm.backendjava.modules.identity.domain.*;
import nwltech.crm.backendjava.shared.web.CrmException;
@Service
@Profile({"dev","prod"})
public class OtpService{
    private final AuthService auth;private final VerificationMailer mail;private final OtpRepository codes;private final IdentityRepository users;private final TransactionTemplate tx;private final String secret;private final boolean signup;
    private final SecureRandom random=new SecureRandom();
    public OtpService(AuthService auth,VerificationMailer mail,OtpRepository codes,IdentityRepository users,TransactionTemplate tx,@Value("${crm.otp.secret:}")String secret,@Value("${crm.demo.signup:false}")boolean signup){
        this.auth=auth;this.mail=mail;this.codes=codes;this.users=users;this.tx=tx;this.secret=secret;this.signup=signup;
    }
    private boolean available(){return mail.available()&&secret.length()>=32;}
    public Map<String,Object> options(){return Map.of("cadastro",available()&&signup,"recuperacao",available(),"demonstracao",signup,"cadastro_demonstracao",signup,"cadastro_habilitado",available()&&signup);}
    private String email(String raw){String s=Objects.toString(raw,"").strip().toLowerCase(Locale.ROOT);if(s.length()>254||!s.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+"))throw CrmException.invalid("E-mail inválido.");return s;}
    private String purpose(String value){String p=Objects.toString(value,"");if(!Set.of("cadastro","recuperacao").contains(p))throw CrmException.invalid("Finalidade inválida.");
        if("cadastro".equals(p)&&!signup)throw CrmException.forbidden();if(!available())throw new CrmException(HttpStatus.SERVICE_UNAVAILABLE,"Envio de códigos desabilitado neste ambiente.");return p;}
    private String digest(String text){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private String codeHash(String key,String nonce,String code){try{Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));return HexFormat.of().formatHex(mac.doFinal((key+":"+nonce+":"+code).getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
    private CrmException invalid(){return CrmException.invalid("Código inválido ou expirado.");}
    public Map<String,Object> issue(String ip,String suppliedEmail,String suppliedPurpose){
        String email=email(suppliedEmail),purpose=purpose(suppliedPurpose),key=digest(purpose+":"+email);long now=Instant.now().getEpochSecond();
        auth.throttle("otp-ip:"+ip,35);auth.throttle("otp:"+digest(email),4);
        var neutral=Map.<String,Object>of("mensagem","Se o endereço puder continuar, o código chegará por e-mail.");
        var user=users.findByEmail(email);boolean active=user.isPresent()&&user.get().usableAt(now);
        if(("cadastro".equals(purpose)&&user.isPresent())||("recuperacao".equals(purpose)&&!active))return neutral;
        String nonce=UUID.randomUUID().toString(),code=String.format(Locale.ROOT,"%06d",random.nextInt(1000000)),version=active?digest(user.get().passwordHash()):"";
        if(!codes.issue(new OtpChallenge(key,nonce,codeHash(key,nonce,code),version,now+600,now)))return neutral;
        try{mail.send(email,code);}catch(CrmException failure){codes.remove(key,nonce);throw failure;}
        return neutral;
    }
    public Map<String,Object> confirm(String ip,String suppliedEmail,String suppliedPurpose,String code,String password){
        String email=email(suppliedEmail),purpose=purpose(suppliedPurpose),key=digest(purpose+":"+email);
        if(code==null||!code.matches("[0-9]{6}")||password==null||password.length()<14||password.length()>128)throw invalid();
        auth.throttle("otp-confirm-ip:"+ip,120);auth.throttle("otp-confirm:"+digest(email),12);
        long now=Instant.now().getEpochSecond();if(!codes.incrementAttempt(key,now))throw invalid();
        OtpChallenge row=codes.findValid(key,now).orElseThrow(this::invalid);
        if(!MessageDigest.isEqual(row.codeHash().getBytes(StandardCharsets.UTF_8),codeHash(key,row.nonce(),code).getBytes(StandardCharsets.UTF_8)))throw invalid();
        return tx.execute(status->{
            if(!codes.consume(key,row.nonce(),Instant.now().getEpochSecond()))throw invalid();
            if("cadastro".equals(purpose)){auth.createAccount(email,password,"reviewer","Demonstração");}
            else{UserCredentials user=users.findByEmail(email).filter(x->x.usableAt(now)).orElseThrow(this::invalid);
                if(!digest(user.passwordHash()).equals(row.passwordVersion())||!users.replacePassword(user.account().id(),user.passwordHash(),auth.hash(password)))throw invalid();
                users.revokeUserSessions(user.account().id());}
            return Map.of("sucesso",true);
        });
    }
}


