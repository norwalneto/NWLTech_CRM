package nwltech.crm.backendjava.modules.identity.application;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Instant;
import java.util.*;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import nwltech.crm.backendjava.modules.identity.domain.*;
import nwltech.crm.backendjava.shared.web.CrmException;

@Service
@Profile({"dev","prod"})
public class AuthService{
    public static final String COOKIE="nwl_v2_session";
    private final IdentityRepository repository;private final PasswordHasher hasher;private final JwtTokens jwt;
    private final SecureRandom random=new SecureRandom();private final String dummy;
    private final Map<String,Window> limits=new LinkedHashMap<>();
    private record Window(long until,int count){}
    public AuthService(IdentityRepository repository,PasswordHasher hasher,JwtTokens jwt){this.repository=repository;this.hasher=hasher;this.jwt=jwt;this.dummy=hasher.encode(UUID.randomUUID().toString());}
    public String hash(String password){try{return hasher.encode(password);}catch(PasswordHasher.Busy e){throw new CrmException(HttpStatus.TOO_MANY_REQUESTS,"Tente novamente em instantes.");}}
    private boolean matches(String password,String hash){try{return hasher.matches(password,hash);}catch(PasswordHasher.Busy e){throw new CrmException(HttpStatus.TOO_MANY_REQUESTS,"Tente novamente em instantes.");}}
    private static String norm(String email){return email==null?"":email.strip().toLowerCase(Locale.ROOT);}
    private static String digest(String value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private synchronized void limit(String key,int max){
        long now=Instant.now().getEpochSecond();limits.entrySet().removeIf(e->e.getValue().until()<now);
        if(limits.size()>10000)throw new CrmException(HttpStatus.TOO_MANY_REQUESTS,"Tente novamente em instantes.");
        Window w=limits.get(key);if(w!=null&&w.count()>=max)throw new CrmException(HttpStatus.TOO_MANY_REQUESTS,"Muitas tentativas. Tente mais tarde.");
        limits.put(key,w==null?new Window(now+900,1):new Window(w.until(),w.count()+1));
    }
    public void throttle(String key,int maximum){limit(key,maximum);}
    public boolean emailRegistered(String email){return repository.findByEmail(norm(email)).isPresent();}
    public boolean masterConfigured(){return repository.masterExists();}
    @Transactional public void provisionMaster(String email,String password){
        email=norm(email);if(email.isBlank()&&(password==null||password.isBlank()))return;
        if(!validEmail(email)||!validPassword(password))throw new IllegalStateException("Defina credenciais locais válidas para o master.");
        if(!repository.masterExists())createAccount(email,password,"master","NWL Tech");
    }
    private static boolean validEmail(String s){return s.length()<=254&&s.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");}
    private static boolean validPassword(String s){return s!=null&&s.length()>=14&&s.length()<=128;}
    @Transactional public Account createAccount(String email,String password,String role,String companyName){
        email=norm(email);if(!validEmail(email)||!validPassword(password))throw CrmException.invalid("E-mail ou senha inválidos.");
        if(!Set.of("master","owner","reviewer").contains(role))throw CrmException.invalid("Perfil inválido.");
        if(companyName==null||companyName.isBlank()||companyName.length()>160)throw CrmException.invalid("Empresa inválida.");
        if("master".equals(role)&&repository.masterExists())throw CrmException.conflict("Master já cadastrado.");
        Account account=new Account(UUID.randomUUID().toString(),UUID.randomUUID().toString(),email,role);
        Long expires="reviewer".equals(role)?Instant.now().getEpochSecond()+14L*86400:null;
        try{repository.createCompanyAndUser(new UserCredentials(account,hash(password),true,expires),companyName);}
        catch(IdentityRepository.Conflict e){throw CrmException.conflict("Conta já cadastrada.");}
        return account;
    }
    @Transactional public Account createReviewer(String username,String password){
        username=norm(username);
        if(!username.matches("[a-z0-9][a-z0-9._-]{2,31}")||"admin".equals(username)||password==null||password.length()<8||password.length()>128)
            throw CrmException.invalid("Usuário ou senha inválidos para demonstração.");
        throttle("review-signup:"+digest(username),5);
        Account account=new Account(UUID.randomUUID().toString(),UUID.randomUUID().toString(),username,"reviewer");
        try{repository.createCompanyAndUser(new UserCredentials(account,hash(password),true,Instant.now().getEpochSecond()+14L*86400),"Demonstração");}
        catch(IdentityRepository.Conflict e){throw CrmException.conflict("Este usuário já está em uso.");}
        return account;
    }
    public record Session(Account account,String token){}
    @Transactional public Session login(String email,String password,String ip,String oldToken){return login(email,password,ip,oldToken,false);}
    @Transactional public Session login(String email,String password,String ip,String oldToken,boolean reviewOnly){
        String identity=norm(email);limit("ip:"+ip,60);limit("user:"+digest(identity),10);
        var user=repository.findByEmail(identity);String candidate=password==null||password.length()>128?"":password;
        boolean valid=matches(candidate,user.map(UserCredentials::passwordHash).orElse(dummy));long now=Instant.now().getEpochSecond();
        if(!valid||user.isEmpty()||!user.get().usableAt(now))throw new CrmException(HttpStatus.UNAUTHORIZED,"E-mail ou senha incorretos.");
        UserCredentials verified=user.get();Account account=verified.account();
        if(reviewOnly&&!"reviewer".equals(account.role()))throw new CrmException(HttpStatus.UNAUTHORIZED,"Usuário ou senha incorretos.");
        if(oldToken!=null)logout(oldToken);
        repository.revokeExpiredSessions(now);
        long expiry=Math.min(now+43200,verified.expiresAt()==null?now+43200:verified.expiresAt());
        String token=jwt.issue(account,expiry);repository.createSession(digest(token),account.id(),expiry);
        return new Session(account,token);
    }
    public Account authenticateToken(String token){
        if(token==null||token.length()>4096)throw CrmException.unauthorized();
        JwtTokens.Verified claims;try{claims=jwt.verify(token);}catch(JwtTokens.Invalid e){throw CrmException.unauthorized();}
        Account account=repository.findSession(digest(token),Instant.now().getEpochSecond()).orElseThrow(CrmException::unauthorized);
        if(!account.id().equals(claims.userId())||!account.companyId().equals(claims.companyId())||!account.role().equals(claims.role()))throw CrmException.unauthorized();
        return account;
    }
    public void logout(String token){if(token!=null&&token.length()<=4096)repository.revokeSession(digest(token));}
    @Transactional public void changePassword(Account account,String current,String next){
        if(("reviewer".equals(account.role())?next==null||next.length()<8||next.length()>128:!validPassword(next)))
            throw CrmException.invalid("Use uma senha de comprimento adequado.");
        var user=repository.findByUserId(account.id()).orElseThrow(CrmException::unauthorized);
        if(current==null||current.length()>128||!matches(current,user.passwordHash()))throw CrmException.forbidden();
        repository.updatePassword(account.id(),hash(next));repository.revokeUserSessions(account.id());
    }
}







