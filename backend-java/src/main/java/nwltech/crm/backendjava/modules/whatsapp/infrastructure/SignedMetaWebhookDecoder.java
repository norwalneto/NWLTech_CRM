package nwltech.crm.backendjava.modules.whatsapp.infrastructure;
import java.util.*;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import nwltech.crm.backendjava.modules.whatsapp.domain.*;
import nwltech.crm.backendjava.shared.web.CrmException;
@Component
@Profile({"dev","prod"})
public class SignedMetaWebhookDecoder implements WebhookDecoder{
    private final String secret,verify,reviewSecret,reviewVerify;private final ObjectMapper mapper;
    public SignedMetaWebhookDecoder(@Value("${crm.whatsapp.app-secret:}")String secret,@Value("${crm.whatsapp.verify-token:}")String verify,@Value("${crm.whatsapp.legacy-credentials-key:}")String legacyKey,@Value("${crm.review.webhook-app-secret:}")String reviewSecret,@Value("${crm.review.webhook-verify-token:}")String reviewVerify,ObjectMapper mapper){this.secret=secret;this.verify=MetaWebhookContract.verificationToken(verify,legacyKey);this.reviewSecret=reviewSecret;this.reviewVerify=reviewVerify;this.mapper=mapper;}
    private boolean same(String a,String b){return a!=null&&b!=null&&MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8),b.getBytes(StandardCharsets.UTF_8));}
    @Override public String verifyChallenge(String mode,String token,String challenge){return challenge(mode,token,challenge,verify);}
    @Override public String verifyReviewChallenge(String mode,String token,String challenge){return challenge(mode,token,challenge,reviewVerify);}
    private String challenge(String mode,String token,String challenge,String expected){
        if(expected.isBlank())throw new CrmException(HttpStatus.SERVICE_UNAVAILABLE,"Token de verificação não configurado.");
        if(!"subscribe".equals(mode)||!same(expected,token)||challenge==null||challenge.isEmpty())throw CrmException.forbidden();return challenge;
    }
    private boolean signed(byte[] raw,String signature,String secret){
        if(secret.isBlank()||signature==null||!signature.startsWith("sha256=")||signature.length()!=71)return false;
        try{Mac hmac=Mac.getInstance("HmacSHA256");hmac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
            return same("sha256="+HexFormat.of().formatHex(hmac.doFinal(raw)),signature.toLowerCase(Locale.ROOT));}catch(Exception e){return false;}
    }
    private static Map<?,?> map(Object value){return value instanceof Map<?,?> m?m:Map.of();}
    private static List<?> list(Object value){return value instanceof List<?> l?l:List.of();}
    private static String val(Map<?,?> data,String key){return Objects.toString(data.get(key),"");}
    private static long instant(Map<?,?> data){try{return Long.parseLong(val(data,"timestamp"));}catch(NumberFormatException e){return Instant.now().getEpochSecond();}}
    private static String text(Map<?,?> data,String type){
        if("text".equals(type))return val(map(data.get("text")),"body");if("button".equals(type))return val(map(data.get("button")),"text");
        if("interactive".equals(type)){Map<?,?> in=map(data.get("interactive"));String s=val(map(in.get("button_reply")),"title");return s.isBlank()?val(map(in.get("list_reply")),"title"):s;}
        String caption=val(map(data.get(type)),"caption");return caption.isBlank()?"["+type+"]":"["+type+"] "+caption;
    }
    @Override public List<MetaWebhookEvent> decode(String signature,byte[] raw){return decode(signature,raw,secret);}
    @Override public List<MetaWebhookEvent> decodeReview(String signature,byte[] raw){return decode(signature,raw,reviewSecret);}
    private List<MetaWebhookEvent> decode(String signature,byte[] raw,String secret){
        if(secret.isBlank())throw new CrmException(HttpStatus.SERVICE_UNAVAILABLE,"App Secret não configurado.");
        if(raw.length>3*1024*1024)throw new CrmException(HttpStatus.PAYLOAD_TOO_LARGE,"Payload muito grande.");
        if(!signed(raw,signature,secret))throw CrmException.forbidden();
        Map<?,?> payload;try{payload=mapper.readValue(raw,Map.class);}catch(Exception ex){throw CrmException.invalid("JSON inválido.");}
        List<MetaWebhookEvent> events=new ArrayList<>();if(!"whatsapp_business_account".equals(val(payload,"object")))return events;
        for(Object e:list(payload.get("entry"))){Map<?,?> entry=map(e);String waba=val(entry,"id");
            for(Object c:list(entry.get("changes"))){Map<?,?> change=map(c),data=map(change.get("value"));String field=val(change,"field"),phone=val(map(data.get("metadata")),"phone_number_id");
                if(!Set.of("messages","smb_message_echoes").contains(field)||waba.isBlank()||phone.isBlank())continue;
                boolean echo="smb_message_echoes".equals(field);Map<String,String> names=new HashMap<>();
                for(Object ce:list(data.get("contacts"))){var contact=map(ce);String name=val(map(contact.get("profile")),"name");names.put(val(contact,"wa_id"),name);names.put(val(contact,"user_id"),name);}
                for(Object s:list(data.get("statuses"))){var status=map(s);events.add(new MetaWebhookEvent.Delivery(waba,phone,val(status,"id"),val(status,"status")));}
                for(Object item:list(data.get(echo?"message_echoes":"messages"))){var msg=map(item);String contact=val(msg,echo?"to":"from"),bsuid=val(msg,echo?"to_user_id":"from_user_id"),type=val(msg,"type");if(type.isBlank())type="unsupported";
                    events.add(new MetaWebhookEvent.Chat(waba,phone,contact,bsuid,names.getOrDefault(contact,names.getOrDefault(bsuid,"")),val(msg,"id"),echo?"sent":"received",type,text(msg,type),instant(msg),val(map(msg.get("referral")),"source_id"),echo));}
            }
        }return events;
    }
}

