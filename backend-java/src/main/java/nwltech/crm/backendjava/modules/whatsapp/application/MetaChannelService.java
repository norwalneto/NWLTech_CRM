package nwltech.crm.backendjava.modules.whatsapp.application;
import nwltech.crm.backendjava.modules.whatsapp.infrastructure.MetaGraph;

import java.util.*;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import nwltech.crm.backendjava.modules.whatsapp.domain.ChannelRepository;
import nwltech.crm.backendjava.modules.whatsapp.domain.MetaGateway;
import nwltech.crm.backendjava.modules.whatsapp.domain.MetaWebhookContract;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import nwltech.crm.backendjava.shared.web.CrmException;
import nwltech.crm.backendjava.shared.security.SecretVault;
import nwltech.crm.backendjava.modules.leads.application.LeadService;

@Service
@Profile({"dev","prod"})
public class MetaChannelService{
    private final ChannelRepository repository;private final SecretVault vault;private final MetaGateway graph;private final ConversationService chats;
    private final String appSecret,verifyToken,callback,embeddedApp,embeddedConfig;
    public MetaChannelService(ChannelRepository repository,SecretVault vault,MetaGateway graph,ConversationService chats,@Value("${crm.whatsapp.app-secret:}")String appSecret,@Value("${crm.whatsapp.verify-token:}")String verifyToken,@Value("${crm.whatsapp.callback:}")String callback,@Value("${crm.whatsapp.app-id:}")String embeddedApp,@Value("${crm.whatsapp.config-id:}")String embeddedConfig,@Value("${crm.whatsapp.legacy-credentials-key:}")String legacyKey,@Value("${crm.whatsapp.public-origin:}")String publicOrigin){
        this.repository=repository;this.vault=vault;this.graph=graph;this.chats=chats;this.appSecret=appSecret;this.verifyToken=MetaWebhookContract.verificationToken(verifyToken,legacyKey);this.callback=MetaWebhookContract.callback(callback,publicOrigin);this.embeddedApp=embeddedApp;this.embeddedConfig=embeddedConfig;
    }
    public record Channel(String waba,String phone,String token,boolean verified){}
    public Channel channel(String company,boolean reveal){
        var result=repository.find(company);
        if(result.isEmpty())return new Channel("","","",false);
        var r=result.get();return new Channel(r.waba(),r.phone(),reveal?vault.open(company+":meta",r.encryptedToken()):r.encryptedToken(),r.verified());
    }
    public boolean embeddedConfigured(){
        return graph.enabled()&&embeddedApp.matches("[0-9]{5,32}")&&embeddedConfig.matches("[0-9]{5,32}")
           &&appSecret.length()>=16&&!callback.isBlank()&&verifyToken.length()>=24;
    }
    public Map<String,Object> config(String company){
        Channel ch=channel(company,false);boolean token=!ch.token().isBlank();
        boolean subscribed=isSubscribed(company);var stored=repository.find(company);
        Long expiry=stored.map(ChannelRepository.Channel::expiresAt).orElse(null);
        boolean valid=expiry==null||expiry>Instant.now().getEpochSecond(),connected=ch.verified()&&token&&subscribed&&valid;
        Map<String,Object> embedded=new LinkedHashMap<>();embedded.put("disponivel",embeddedConfigured());
        embedded.put("conectado",connected);embedded.put("vinculado",!ch.phone().isBlank());embedded.put("autorizado",token&&valid);
        embedded.put("telefone",stored.map(ChannelRepository.Channel::displayPhone).orElse(""));embedded.put("nome_verificado",stored.map(ChannelRepository.Channel::verifiedName).orElse(""));
        embedded.put("expira_em",expiry);
        Map<String,Object> config=new LinkedHashMap<>();
        config.put("sucesso",true);config.put("webhook",MetaWebhookContract.COMPANY_CALLBACK);config.put("phone_number_id",ch.phone());config.put("waba_id",ch.waba());
        config.put("configurados",Map.of("phone_number_id",!ch.phone().isBlank(),"waba_id",!ch.waba().isBlank(),"access_token",token,"verify_token",!verifyToken.isBlank(),"app_secret",!appSecret.isBlank()));
        config.put("do_ambiente",List.of("verify_token","app_secret"));config.put("canal_ativo","empresa");config.put("coexistencia",embedded);
        config.put("integracao_real_habilitada",graph.enabled());config.put("conectado",connected);config.put("recebimento_ativo",subscribed&&valid);
        config.put("telefone",embedded.get("telefone"));config.put("nome_verificado",embedded.get("nome_verificado"));config.put("expira_em",expiry);return config;
    }
    private boolean isSubscribed(String company){return repository.find(company).map(ChannelRepository.Channel::subscribed).orElse(false);}
    public void markSubscribed(String company){repository.markSubscribed(company);}
    public void setExpiry(String company,long expiry){repository.setExpiry(company,expiry);}
    public void setIdentity(String company,Object phone,Object name){
        String display=Objects.toString(phone,""),verified=Objects.toString(name,"");
        repository.setIdentity(company,display.substring(0,Math.min(60,display.length())),verified.substring(0,Math.min(255,verified.length())));
    }
    public static String id(Object value){String s=Objects.toString(value,"").strip();if(!s.matches("[0-9]{5,32}"))throw CrmException.invalid("Identificador Meta inválido.");return s;}
    @Transactional public void save(String company,String waba,String phone,String token,boolean verified){
        waba=id(waba);phone=id(phone);
        if(token==null||token.isBlank()||token.length()>4096)throw CrmException.invalid("Informe o token do WhatsApp.");
        String encrypted=vault.seal(company+":meta",token);
        try{repository.reserve(company,waba,phone,encrypted,verified);}
        catch(ChannelRepository.Conflict e){throw CrmException.conflict("Não é possível sobrescrever ou vincular um número já utilizado.");}
    }
    @Transactional public void saveManual(String company,Map<String,Object> input){
        Channel old=channel(company,true);
        if(input.containsKey("verify_token")||input.containsKey("app_secret"))throw CrmException.invalid("Configure App Secret e token de verificação nas variáveis locais, não no navegador.");
        String incoming=Objects.toString(input.get("access_token"),"").strip();
        save(company,id(input.getOrDefault("waba_id",old.waba())),id(input.getOrDefault("phone_number_id",old.phone())),
            incoming.isBlank()?old.token():incoming,false);
    }
    public Channel ready(String company){
        graph.requireEnabled();Channel c=channel(company,true);
        if(c.waba().isBlank()||c.phone().isBlank()||c.token().isBlank())throw CrmException.conflict("Configure o canal WhatsApp.");
        Long expiry=repository.find(company).map(ChannelRepository.Channel::expiresAt).orElse(null);if(expiry!=null&&expiry<=Instant.now().getEpochSecond())throw CrmException.conflict("Autorização expirada. Reconecte seu WhatsApp.");
        return c;
    }
    public Object test(String company){
        Channel c=ready(company);
        var actual=graph.get(c.phone(),c.token(),Map.of("fields","id,display_phone_number,verified_name"));
        if(!c.phone().equals(Objects.toString(actual.get("id"),"")))throw CrmException.conflict("A Meta retornou outro número.");
        verifyPhone(c.waba(),c.phone(),c.token());
        repository.markVerified(company,c.phone());setIdentity(company,actual.get("display_phone_number"),actual.get("verified_name"));
        return Map.of("sucesso",true,"numero",actual,"numero_verificado",true,"conectado",isSubscribed(company));
    }
    public void verifyPhone(String waba,String phone,String token){
        String cursor="";Set<String> seen=new HashSet<>();
        for(int i=0;i<10;i++){
            Map<String,Object> q=new HashMap<>(Map.of("fields","id,display_phone_number,verified_name","limit",100));if(!cursor.isBlank())q.put("after",cursor);
            var data=graph.get(waba+"/phone_numbers",token,q);
            if(!(data.get("data") instanceof List<?> rows))break;
            if(rows.stream().anyMatch(x->x instanceof Map<?,?> r&&phone.equals(Objects.toString(r.get("id"),""))))return;
            cursor=nextCursor(data);if(cursor.isBlank()||!seen.add(cursor))break;
        }
        throw CrmException.conflict("A Meta não confirmou o número na conta autorizada.");
    }
    public Object activate(String company){
        Channel c=ready(company);if(!c.verified())throw CrmException.conflict("Teste o número antes de ativar recebimento.");
        subscribe(c.waba(),c.token());markSubscribed(company);return Map.of("sucesso",true,"conectado",true);
    }
    public void subscribe(String waba,String token){
        if(!callback.startsWith("https://")||verifyToken.length()<24||appSecret.isBlank())throw CrmException.conflict("Configure callback HTTPS e segredo da Meta antes de ativar.");
        var result=graph.post(id(waba)+"/subscribed_apps",token,Map.of("override_callback_uri",callback,"verify_token",verifyToken));
        if(!Boolean.TRUE.equals(result.get("success")))throw new CrmException(HttpStatus.BAD_GATEWAY,"A Meta não confirmou a inscrição.");
    }
    private static String nextCursor(Map<String,Object> page){
        if(!(page.get("paging") instanceof Map<?,?> paging)||Objects.toString(paging.get("next"),"").isBlank())return "";
        return paging.get("cursors") instanceof Map<?,?> cursors?Objects.toString(cursors.get("after"),""):"";
    }
    private static boolean hasNextPage(Map<String,Object> page){return page.get("paging") instanceof Map<?,?> p&&!Objects.toString(p.get("next"),"").isBlank();}
    public record TemplateCatalog(List<Map<String,Object>> items,boolean complete){}
    public TemplateCatalog catalog(String company,boolean approved,String statusFilter){
        Channel c=ready(company);String after="";Set<String> cursors=new HashSet<>(),seen=new HashSet<>();List<Map<String,Object>> items=new ArrayList<>();boolean complete=false;
        for(int page=0;page<10;page++){
            Map<String,Object> query=new HashMap<>(Map.of("fields","id,name,status,category,language,components","limit",100));if(!after.isBlank())query.put("after",after);
            var data=graph.get(c.waba()+"/message_templates",c.token(),query);
            if(!(data.get("data") instanceof List<?> rows))throw new CrmException(HttpStatus.BAD_GATEWAY,"A Meta não confirmou a lista de modelos.");
            for(Object item:rows){
                if(!(item instanceof Map<?,?> t))continue;
                String name=Objects.toString(t.get("name"),""),language=Objects.toString(t.get("language"),""),status=Objects.toString(t.get("status"),"UNKNOWN").toUpperCase(Locale.ROOT);
                if(approved&&!"APPROVED".equals(status)||statusFilter!=null&&!statusFilter.isBlank()&&!status.equals(statusFilter.strip().toUpperCase(Locale.ROOT)))continue;
                if(!seen.add(name+"\u0001"+language))continue;
                List<?> components=t.get("components") instanceof List<?> list?list:List.of();String body="";
                for(Object component:components)if(component instanceof Map<?,?> comp&&"BODY".equalsIgnoreCase(Objects.toString(comp.get("type"),""))){body=Objects.toString(comp.get("text"),"");break;}
                Map<String,Object> view=new LinkedHashMap<>();view.put("id",Objects.toString(t.get("id"),""));view.put("name",name);view.put("language",language);view.put("category",Objects.toString(t.get("category"),""));view.put("status",status);view.put("corpo",body);view.put("components",components);items.add(view);
            }
            if(!hasNextPage(data)){complete=true;break;}
            after=nextCursor(data);if(after.isBlank()||!cursors.add(after))break;
        }
        return new TemplateCatalog(items,complete);
    }
    public List<?> templates(String company,boolean approved){return catalog(company,approved,null).items();}
    public Map<String,Object> catalogView(String company,boolean approved,String status){
        TemplateCatalog catalog=catalog(company,approved,status);
        return Map.of("sucesso",true,"total",catalog.items().size(),"completa",catalog.complete(),"templates",catalog.items(),"aprovados",catalog.items().stream().filter(t->"APPROVED".equals(t.get("status"))).toList());
    }
    public Object createTemplate(String company,Map<String,Object> in){
        Channel c=ready(company);String name=Objects.toString(in.get("nome"),""),category=Objects.toString(in.getOrDefault("categoria","UTILITY")),language=Objects.toString(in.getOrDefault("idioma","pt_BR")),body=Objects.toString(in.get("corpo"),"").strip();
        if(!name.matches("[a-z0-9_]{1,512}")||!Set.of("MARKETING","UTILITY","AUTHENTICATION").contains(category)||!language.matches("[A-Za-z_]{2,16}")||body.isBlank()||body.length()>1024)throw CrmException.invalid("Modelo inválido.");
        var result=graph.post(c.waba()+"/message_templates",c.token(),Map.of("name",name,"category",category,"language",language,"components",List.of(Map.of("type","BODY","text",body))));
        return Map.of("sucesso",true,"resposta_meta",result,"status_meta",Objects.toString(result.get("status"),"UNKNOWN"));
    }
    @Transactional public Object send(String company,Map<String,Object> in,boolean template){
        chats.lockCompany(company);
        return sendInternal(company,in,template,true);
    }
    @Transactional public void sendAutomatic(String company,String conversation,long expectedMessage,String text,boolean handoff){
        chats.lockCompany(company);
        var detail=chats.detail(company,conversation);
        if(!"received".equals(detail.get("ultima_direcao"))||Boolean.TRUE.equals(detail.get("ia_pausada"))||!Boolean.TRUE.equals(detail.get("janela_24h"))||!(detail.get("ultimo_id") instanceof Number n)||n.longValue()!=expectedMessage)
            throw CrmException.conflict("A conversa mudou; resposta automática cancelada.");
        try{sendInternal(company,Map.of("conversa_id",conversation,"mensagem",text),false,false);}
        finally{if(handoff)chats.pause(company,conversation,true);}
    }
    private Object sendInternal(String company,Map<String,Object> in,boolean template,boolean manual){
        Channel c=ready(company);if(!c.verified())throw CrmException.conflict("Valide o canal antes de enviar.");
        String conversation=Objects.toString(in.get("conversa_id"),""),phone=Objects.toString(in.get("telefone"),""),bsuid="";
        Map<String,Object> previous=null;
        if(!conversation.isBlank()){
            previous=chats.detail(company,conversation);String stored=Objects.toString(previous.get("telefone"),"");
            if(!phone.isBlank()&&!Objects.equals(LeadService.phoneKey(phone),LeadService.phoneKey(stored)))throw CrmException.invalid("O destinatário não corresponde à conversa.");
            phone=stored;bsuid=Objects.toString(previous.get("bsuid"),"");
        }
        String number=LeadService.phoneKey(phone);if(number==null&&bsuid.isBlank())throw CrmException.invalid("Informe um contato.");
        Map<String,Object> data=new LinkedHashMap<>();data.put("messaging_product","whatsapp");data.put("recipient_type","individual");
        if(number!=null)data.put("to",number);else data.put("recipient",bsuid);
        String body,kind;
        if(template){
            String name=Objects.toString(in.get("template_nome"),""),lang=Objects.toString(in.getOrDefault("idioma","pt_BR"));
            if(!name.matches("[a-z0-9_]{1,512}")||!lang.matches("[A-Za-z_]{2,16}"))throw CrmException.invalid("Modelo inválido.");
            if(templates(company,true).stream().noneMatch(x->x instanceof Map<?,?> m&&name.equals(m.get("name"))&&lang.equals(m.get("language"))))throw CrmException.conflict("Use um modelo aprovado pela Meta.");
            kind="template";body="Modelo: "+name+" · "+lang;data.put("type",kind);data.put("template",Map.of("name",name,"language",Map.of("code",lang)));
        }else{
            if(previous==null||!Boolean.TRUE.equals(previous.get("janela_24h")))throw CrmException.conflict("Fora da janela de 24 horas. Use modelo aprovado.");
            body=Objects.toString(in.get("mensagem"),"").strip();if(body.isBlank()||body.length()>4096)throw CrmException.invalid("Mensagem inválida.");
            kind="text";data.put("type",kind);data.put("text",Map.of("body",body,"preview_url",false));
        }
        var result=graph.post(c.phone()+"/messages",c.token(),data);
        if(!(result.get("messages")instanceof List<?> rows)||rows.isEmpty()||!(rows.getFirst()instanceof Map<?,?> first)||Objects.toString(first.get("id"),"").isBlank())throw new CrmException(HttpStatus.BAD_GATEWAY,"Envio não confirmado pela Meta; não repita automaticamente.");
        String id=chats.record(company,number,bsuid,Objects.toString(in.get("nome_contato"),""),Objects.toString(first.get("id")),"sent",kind,body,Instant.now().getEpochSecond(),"",false);
        if(id==null)throw new CrmException(HttpStatus.BAD_GATEWAY,"A Meta aceitou, mas o registro local não foi confirmado.");
        if(manual)chats.pause(company,id,true);
        return Map.of("sucesso",true,"conversa",chats.detail(company,id));
    }
}








