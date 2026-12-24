package nwltech.crm.backendjava.modules.whatsapp.application;
import nwltech.crm.backendjava.modules.whatsapp.infrastructure.MetaGraph;
import nwltech.crm.backendjava.modules.whatsapp.application.MetaChannelService;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Instant;
import java.util.*;
import nwltech.crm.backendjava.modules.whatsapp.domain.MetaGateway;
import nwltech.crm.backendjava.modules.whatsapp.domain.SignupAttemptRepository;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;


import tools.jackson.databind.ObjectMapper;
import nwltech.crm.backendjava.modules.identity.domain.Account;
import nwltech.crm.backendjava.modules.identity.application.AuthService;
import nwltech.crm.backendjava.shared.web.CrmException;
import nwltech.crm.backendjava.shared.security.SecretVault;

@Service
@Profile({"dev","prod"})
public class EmbeddedSignupService{
    private static final String MANAGEMENT="whatsapp_business_management", MESSAGING="whatsapp_business_messaging";
    private final MetaGateway graph;private final SecretVault vault;private final MetaChannelService channels;private final SignupAttemptRepository attempts;private final ObjectMapper mapper;
    private final String appId,configId,secret;
    private final SecureRandom random=new SecureRandom();
    public EmbeddedSignupService(MetaGateway graph,SecretVault vault,MetaChannelService channels,SignupAttemptRepository attempts,ObjectMapper mapper,
      @Value("${crm.whatsapp.app-id:}")String appId,@Value("${crm.whatsapp.config-id:}")String configId,@Value("${crm.whatsapp.app-secret:}")String secret){
        this.graph=graph;this.vault=vault;this.channels=channels;this.attempts=attempts;this.mapper=mapper;this.appId=appId;this.configId=configId;this.secret=secret;
    }
    private Account owner(Account account){
        if(!Set.of("master","owner").contains(account.role()))throw CrmException.forbidden();
        graph.requireEnabled();if(!channels.embeddedConfigured()||!appId.matches("[0-9]{5,32}")||!configId.matches("[0-9]{5,32}")||secret.isBlank())throw CrmException.conflict("Cadastro incorporado não configurado neste ambiente.");
        return account;
    }
    private String hash(String s){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private static String str(Object o){return Objects.toString(o,"");}
    private static Map<?,?> map(Object o){return o instanceof Map<?,?> m?m:Map.of();}
    private static List<?> list(Object o){return o instanceof List<?> l?l:List.of();}
    private String attempt(Account a,String sessionToken,String phase,String selection){
        long now=Instant.now().getEpochSecond();byte[] bytes=new byte[32];random.nextBytes(bytes);String token=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        if(!attempts.create(hash(token),a.id(),hash(sessionToken),phase,selection,now,now+600))throw new CrmException(HttpStatus.TOO_MANY_REQUESTS,"Muitas tentativas; aguarde alguns minutos.");return token;
    }
    private String consume(Account a,String sessionToken,String token,String phase){
        if(token==null||!token.matches("[A-Za-z0-9_-]{43}"))throw CrmException.conflict("Tentativa inválida.");
        return attempts.consume(hash(token),a.id(),hash(sessionToken),phase,Instant.now().getEpochSecond()).orElseThrow(()->CrmException.conflict("Tentativa expirada ou já usada. Inicie novamente."));
    }
    public Object start(Account account,String sessionToken){
        Account a=owner(account);
        return Map.of("tentativa",attempt(a,sessionToken,"AUTH",""),"app_id",appId,"config_id",configId,"versao",graph.version());
    }
    private record Authorization(String token,long expires){}
    private Authorization authorize(String code,String waba){
        if(code==null||code.length()<8||code.length()>4096)throw CrmException.invalid("Código de autorização inválido.");
        var result=graph.get("oauth/access_token","",Map.of("client_id",appId,"client_secret",secret,"code",code));
        String token=str(result.get("access_token"));
        if(!token.matches("[A-Za-z0-9_.|~-]{8,4096}"))throw new CrmException(HttpStatus.BAD_GATEWAY,"A Meta não retornou uma credencial válida.");
        Map<?,?> debug=map(graph.get("debug_token",appId+"|"+secret,Map.of("input_token",token)).get("data"));
        if(!Boolean.TRUE.equals(debug.get("is_valid"))||!appId.equals(str(debug.get("app_id")))||
            !list(debug.get("scopes")).containsAll(List.of(MANAGEMENT,MESSAGING)))throw CrmException.conflict("Autorização Meta inválida ou permissões incompletas.");
        boolean management=false;
        for(Object item:list(debug.get("granular_scopes"))){Map<?,?> scope=map(item);String s=str(scope.get("scope"));var targets=list(scope.get("target_ids"));
            if(Set.of(MANAGEMENT,MESSAGING).contains(s)&&!targets.isEmpty()){
                if(targets.stream().noneMatch(t->waba.equals(str(t))))throw CrmException.forbidden();
                if(MANAGEMENT.equals(s))management=true;
            }
        }
        if(!management)throw CrmException.forbidden();
        long expires=Long.MAX_VALUE;
        for(String field:List.of("expires_at","data_access_expires_at"))if(debug.get(field)instanceof Number n&&n.longValue()>0)expires=Math.min(expires,n.longValue());
        if(expires<=Instant.now().getEpochSecond())throw CrmException.conflict("Autorização expirada.");
        return new Authorization(token,expires);
    }
    private List<Map<String,Object>> phones(String waba,String selected,String token){
        List<Map<String,Object>> eligible=new ArrayList<>();String after="";
        for(int page=0;page<5;page++){
            Map<String,Object> params=new HashMap<>(Map.of("fields","id,is_on_biz_app,platform_type,verified_name,display_phone_number","limit",100));
            if(!after.isBlank())params.put("after",after);
            var response=graph.get(waba+"/phone_numbers",token,params);
            if(!(response.get("data")instanceof List<?> numbers))throw new CrmException(HttpStatus.BAD_GATEWAY,"A Meta não confirmou os números.");
            for(Object item:numbers){
                var n=map(item);String id=str(n.get("id"));
                if(!id.matches("[0-9]{5,32}")||(!selected.isBlank()&&!selected.equals(id)))continue;
                if(Boolean.TRUE.equals(n.get("is_on_biz_app"))&&"CLOUD_API".equals(n.get("platform_type"))){
                    Map<String,Object> data=Map.of("id",id,"display_phone_number",str(n.get("display_phone_number")),"verified_name",str(n.get("verified_name")));
                    if(!selected.isBlank())return List.of(data);eligible.add(data);
                }
            }
            var paging=map(response.get("paging"));if(str(paging.get("next")).isBlank())break;
            String next=str(map(paging.get("cursors")).get("after"));if(next.isBlank()||next.equals(after)||page==4)throw CrmException.conflict("Selecione o número na etapa de autorização.");
            after=next;
        }
        if(eligible.isEmpty())throw CrmException.conflict("Nenhum número elegível para coexistência. Confirme a opção na Meta.");
        return eligible;
    }
    private Object activate(Account a,String waba,Map<?,?> number,String token,long expiry){
        if(expiry<=Instant.now().getEpochSecond())throw CrmException.conflict("Autorização expirada.");
        String phone=MetaChannelService.id(number.get("id"));
        // Reserve the verified phone locally before the external subscription. A failed subscription does not mark the channel connected.
        channels.save(a.companyId(),waba,phone,token,false);
        channels.subscribe(waba,token);
        channels.save(a.companyId(),waba,phone,token,true);channels.markSubscribed(a.companyId());channels.setIdentity(a.companyId(),number.get("display_phone_number"),number.get("verified_name"));
        if(expiry!=Long.MAX_VALUE)channels.setExpiry(a.companyId(),expiry);
        return Map.of("conectado",true,"telefone",str(number.get("display_phone_number")),"nome_verificado",str(number.get("verified_name")));
    }
    public Object finish(Account account,String sessionToken,Map<String,Object> input){
        Account a=owner(account);consume(a,sessionToken,str(input.get("tentativa")),"AUTH");
        String waba=MetaChannelService.id(input.get("waba_id")),phone=str(input.get("phone_number_id"));
        var existing=channels.channel(a.companyId(),false);if(!existing.waba().isBlank()&&!existing.waba().equals(waba))throw CrmException.conflict("Empresa já possui outro canal.");
        if(phone.isBlank())phone=existing.phone();else phone=MetaChannelService.id(phone);
        Authorization grant=authorize(str(input.get("codigo")),waba);var numbers=phones(waba,phone,grant.token());
        if(numbers.size()==1)return activate(a,waba,numbers.getFirst(),grant.token(),grant.expires());
        String sealed;
        try{sealed=vault.seal(a.companyId()+":meta-selection",mapper.writeValueAsString(Map.of("waba",waba,"token",grant.token(),"expires",grant.expires(),"numbers",numbers)));}
        catch(CrmException e){throw e;}catch(Exception e){throw new CrmException(HttpStatus.SERVICE_UNAVAILABLE,"Seleção indisponível.");}
        return Map.of("tentativa_escolha",attempt(a,sessionToken,"CHOOSE",sealed),"numeros",numbers);
    }
    public Object choose(Account account,String sessionToken,Map<String,Object> input){
        Account a=owner(account);String selected=MetaChannelService.id(input.get("phone_number_id")),sealed=consume(a,sessionToken,str(input.get("tentativa")),"CHOOSE");
        Map<?,?> grant;
        try{grant=mapper.readValue(vault.open(a.companyId()+":meta-selection",sealed),Map.class);}catch(Exception e){throw CrmException.conflict("A escolha expirou. Recomece.");}
        for(Object object:list(grant.get("numbers"))){var number=map(object);if(selected.equals(str(number.get("id")))){
            long expiry=grant.get("expires")instanceof Number n?n.longValue():0;return activate(a,MetaChannelService.id(grant.get("waba")),number,str(grant.get("token")),expiry);
        }}
        throw CrmException.forbidden();
    }
}






