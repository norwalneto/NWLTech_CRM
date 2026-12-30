package nwltech.crm.backendjava.modules.mcpoauth.application;

import java.net.URI;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import nwltech.crm.backendjava.modules.identity.domain.Account;
import nwltech.crm.backendjava.modules.companies.application.CompanyProfileService;
import nwltech.crm.backendjava.modules.mcpoauth.domain.OAuthRules;
import nwltech.crm.backendjava.shared.web.CrmException;

@Service
@Profile({"dev","prod"})
public class McpOAuthService {
    private final JdbcTemplate db;
    private final CompanyProfileService profiles;
    private final McpBusinessTools business;
    private final McpWhatsAppTools whatsapp;
    private final McpSearchTools search;
    private final boolean enabled;
    private final String issuer;
    private static final int ACCESS_TTL=3600, REFRESH_TTL=30*86400, CODE_TTL=180;
    public McpOAuthService(JdbcTemplate db, CompanyProfileService profiles,McpBusinessTools business,McpWhatsAppTools whatsapp,McpSearchTools search,@Value("${crm.mcp.oauth.enabled:false}")boolean enabled,@Value("${crm.mcp.oauth.issuer:}")String issuer){
        this.db=db;this.profiles=profiles;this.business=business;this.whatsapp=whatsapp;this.search=search;this.enabled=enabled;
        this.issuer=issuer==null?"":issuer;
        if(enabled){URI u=URI.create(this.issuer);if(!"https".equals(u.getScheme())||u.getHost()==null||u.getUserInfo()!=null||u.getQuery()!=null||u.getFragment()!=null||!u.getPath().isEmpty())throw new IllegalArgumentException("MCP OAuth issuer inválido");}
    }
    public record Client(String id,String label,String provider,String redirectUri,String scopes,boolean active,long createdAt,Long lastAuthorizedAt){}
    private static long now(){return Instant.now().getEpochSecond();}
    private static String val(Map<String,String> fields,String key){return Objects.toString(fields.get(key),"");}
    private static String accountCompany(Account a){if(!Set.of("master","owner").contains(a.role()))throw CrmException.forbidden();return a.companyId();}
    private void requireEnabled(){if(!enabled)throw new CrmException(HttpStatus.SERVICE_UNAVAILABLE,"Integração OAuth ainda não habilitada neste ambiente.");}
    public Map<String,Object> list(Account a){
        String company=accountCompany(a);
        return Map.of("enabled",enabled,"endpoint",enabled?issuer+"/mcp":"","canUseSearch",a.master(),"clients",db.query("SELECT * FROM crm_v2_mcp_clients WHERE company_id=? ORDER BY created_at DESC",(rs,n)->new Client(rs.getString("id"),rs.getString("label"),rs.getString("provider"),rs.getString("redirect_uri"),rs.getString("scopes"),rs.getBoolean("active"),rs.getLong("created_at"),rs.getObject("last_authorized_at",Long.class)),company));
    }
    @Transactional public Map<String,Object> register(Account a, Map<String,String> in){
        String company=accountCompany(a);requireEnabled();
        // Lock tenant row to serialize limits, no cross-company records are accepted from input.
        db.queryForObject("SELECT id FROM crm_v2_companies WHERE id=? FOR UPDATE",String.class,company);
        String label=val(in,"label").strip(),provider=val(in,"provider");
        if(label.isEmpty()||label.length()>80||!OAuthRules.PROVIDERS.contains(provider))throw CrmException.invalid("Informe nome e provedor válidos.");
        String redirect=OAuthRules.redirect(val(in,"redirectUri")),scopes=OAuthRules.scopes(val(in,"scopes"));
        if(OAuthRules.includes(scopes,McpSearchTools.SCOPE)&&!a.master())throw CrmException.forbidden();
        Integer count=db.queryForObject("SELECT COUNT(*) FROM crm_v2_mcp_clients WHERE company_id=? AND active=TRUE",Integer.class,company);
        if(count!=null&&count>=20)throw CrmException.conflict("Limite de 20 conectores ativos.");
        String id=UUID.randomUUID().toString();
        db.update("INSERT INTO crm_v2_mcp_clients(id,company_id,label,provider,redirect_uri,scopes,active,created_at) VALUES(?,?,?,?,?,?,TRUE,?)",id,company,label,provider,redirect,scopes,now());
        return Map.of("clientId",id,"tokenEndpointAuthMethod","none");
    }
    @Transactional public void allowSearch(Account a,String id){
        requireEnabled();if(!a.master())throw CrmException.forbidden();
        var row=client(a,id,true);
        String scopes=(String)row.get("scopes");
        if(!OAuthRules.includes(scopes,McpSearchTools.SCOPE))
            db.update("UPDATE crm_v2_mcp_clients SET scopes=? WHERE id=? AND company_id=?",OAuthRules.scopes(scopes+" "+McpSearchTools.SCOPE),id,a.companyId());
    }
    @Transactional public void revoke(Account a,String id){
        String company=accountCompany(a);
        int result=db.update("UPDATE crm_v2_mcp_clients SET active=FALSE WHERE id=? AND company_id=?",id,company);
        if(result!=1)throw CrmException.notFound();
        db.update("DELETE FROM crm_v2_mcp_codes WHERE client_id=?",id);
        db.update("DELETE FROM crm_v2_mcp_grants WHERE client_id=?",id);
    }
    private Map<String,Object> client(Account a,String id,boolean lock){
        String company=accountCompany(a);
        var rows=db.queryForList("SELECT * FROM crm_v2_mcp_clients WHERE id=? AND company_id=? AND active=TRUE"+(lock?" FOR UPDATE":""),id,company);
        if(rows.size()!=1)throw CrmException.notFound();return rows.getFirst();
    }
    private void resource(String resource){if(!issuer.concat("/mcp").equals(resource))throw CrmException.invalid("Recurso OAuth inválido.");}
    private record Request(Map<String,Object> client,String id,String redirect,String scope,String challenge,String state){}
    private Request validate(Account a,Map<String,String> p,boolean lock){
        requireEnabled();
        if(!"code".equals(val(p,"response_type"))||!"S256".equals(val(p,"code_challenge_method"))||!OAuthRules.opaque(val(p,"code_challenge")))throw CrmException.invalid("Use autorização por código com PKCE S256.");
        resource(val(p,"resource"));
        String id=val(p,"client_id"),redirect=OAuthRules.redirect(val(p,"redirect_uri")),scope=OAuthRules.scopes(val(p,"scope")),state=OAuthRules.state(val(p,"state"));
        if(OAuthRules.includes(scope,McpSearchTools.SCOPE)&&!a.master())throw CrmException.forbidden();
        Map<String,Object> row=client(a,id,lock);
        if(!redirect.equals(row.get("redirect_uri"))||!OAuthRules.includes((String)row.get("scopes"),scope))throw CrmException.invalid("Retorno ou permissões não autorizados para este conector.");
        return new Request(row,id,redirect,scope,val(p,"code_challenge"),state);
    }
    public Map<String,Object> preview(Account a,Map<String,String> p){
        Request r=validate(a,p,false);
        return Map.of("label",r.client.get("label"),"provider",r.client.get("provider"),"redirectUri",r.redirect,"scopes",r.scope);
    }
    @Transactional public Map<String,String> consent(Account a,Map<String,String> p){
        Request r=validate(a,p,true);
        if("deny".equals(val(p,"decision")))return Map.of("redirect",OAuthRules.deny(r.redirect,r.state));
        if(!"allow".equals(val(p,"decision")))throw CrmException.invalid("Escolha autorizar ou recusar.");
        String code=OAuthRules.randomToken();
        db.update("DELETE FROM crm_v2_mcp_codes WHERE client_id=? AND expires_at<?",r.id,now());
        db.update("INSERT INTO crm_v2_mcp_codes(code_hash,client_id,user_id,challenge,scopes,expires_at) VALUES(?,?,?,?,?,?)",OAuthRules.hash(code),r.id,a.id(),r.challenge,r.scope,now()+CODE_TTL);
        return Map.of("redirect",OAuthRules.callback(r.redirect,code,r.state));
    }
    private static long num(Object v){return ((Number)v).longValue();}
    private static CrmException invalidGrant(){return CrmException.invalid("invalid_grant");}
    private Map<String,Object> lockClient(String id){
        if(!id.matches("[0-9a-fA-F-]{36}"))throw invalidGrant();
        var rows=db.queryForList("SELECT * FROM crm_v2_mcp_clients WHERE id=? AND active=TRUE FOR UPDATE",id);
        if(rows.size()!=1)throw invalidGrant();return rows.getFirst();
    }
    private void requireActiveUser(String user,String company){
        Integer n=db.queryForObject("SELECT COUNT(*) FROM crm_v2_users WHERE id=? AND company_id=? AND active=TRUE AND role IN ('master','owner') AND (expires_at IS NULL OR expires_at>?)",Integer.class,user,company,now());
        if(n==null||n!=1)throw invalidGrant();
    }
    @Transactional public Map<String,Object> token(Map<String,String> p){
        requireEnabled();resource(val(p,"resource"));
        String client=val(p,"client_id"),type=val(p,"grant_type");Map<String,Object> c=lockClient(client);
        String user,scope,oldId=null;long refreshExpires,authorizedAt;
        if("authorization_code".equals(type)){
            String code=val(p,"code");if(!OAuthRules.opaque(code)||!c.get("redirect_uri").equals(val(p,"redirect_uri")))throw invalidGrant();
            var rows=db.queryForList("SELECT * FROM crm_v2_mcp_codes WHERE code_hash=? AND client_id=? FOR UPDATE",OAuthRules.hash(code),client);
            if(rows.size()!=1)throw invalidGrant();var row=rows.getFirst();
            if(num(row.get("expires_at"))<=now()||!OAuthRules.pkce(val(p,"code_verifier"),(String)row.get("challenge")))throw invalidGrant();
            user=(String)row.get("user_id");scope=(String)row.get("scopes");
            db.update("DELETE FROM crm_v2_mcp_codes WHERE code_hash=?",OAuthRules.hash(code));refreshExpires=now()+REFRESH_TTL;authorizedAt=num(row.get("expires_at"))-CODE_TTL;
        }else if("refresh_token".equals(type)){
            String refresh=val(p,"refresh_token");if(!OAuthRules.opaque(refresh))throw invalidGrant();
            var rows=db.queryForList("SELECT * FROM crm_v2_mcp_grants WHERE refresh_hash=? AND client_id=? FOR UPDATE",OAuthRules.hash(refresh),client);
            if(rows.size()!=1||num(rows.getFirst().get("refresh_expires"))<=now())throw invalidGrant();
            var row=rows.getFirst();user=(String)row.get("user_id");scope=(String)row.get("scopes");oldId=(String)row.get("id");refreshExpires=num(row.get("refresh_expires"));authorizedAt=num(row.get("authorized_at"));
            if(!val(p,"scope").isBlank()){String requested=OAuthRules.scopes(val(p,"scope"));if(!OAuthRules.includes(scope,requested))throw invalidGrant();scope=requested;}
        }else throw CrmException.invalid("unsupported_grant_type");
        requireActiveUser(user,(String)c.get("company_id"));
        if(!OAuthRules.includes((String)c.get("scopes"),scope))throw invalidGrant();
        if(OAuthRules.includes(scope,McpSearchTools.SCOPE)){
            Integer masters=db.queryForObject("SELECT COUNT(*) FROM crm_v2_users WHERE id=? AND company_id=? AND role='master'",Integer.class,user,c.get("company_id"));
            if(masters==null||masters!=1)throw invalidGrant();
        }
        String access=OAuthRules.randomToken(),refresh=OAuthRules.randomToken();
        if(oldId!=null)db.update("DELETE FROM crm_v2_mcp_grants WHERE id=?",oldId);
        db.update("DELETE FROM crm_v2_mcp_grants WHERE client_id=? AND refresh_expires<?",client,now());
        db.update("INSERT INTO crm_v2_mcp_grants(id,client_id,user_id,access_hash,refresh_hash,scopes,access_expires,refresh_expires,authorized_at) VALUES(?,?,?,?,?,?,?,?,?)",UUID.randomUUID().toString(),client,user,OAuthRules.hash(access),OAuthRules.hash(refresh),scope,now()+ACCESS_TTL,refreshExpires,authorizedAt);
        db.update("UPDATE crm_v2_mcp_clients SET last_authorized_at=? WHERE id=?",now(),client);
        return Map.of("access_token",access,"refresh_token",refresh,"token_type","Bearer","expires_in",ACCESS_TTL,"scope",scope);
    }
    public Object resourceAccess(String authorization,String op){return resourceAccess(authorization,op,Map.of());}
    public Object resourceAccess(String authorization,String op,Map<String,Object> arguments){
        requireEnabled();
        if(authorization==null||!authorization.startsWith("Bearer ")||!OAuthRules.opaque(authorization.substring(7)))throw CrmException.unauthorized();
        var rows=db.queryForList("SELECT g.scopes,g.user_id,g.authorized_at,c.company_id,u.role FROM crm_v2_mcp_grants g JOIN crm_v2_mcp_clients c ON g.client_id=c.id JOIN crm_v2_users u ON g.user_id=u.id AND u.company_id=c.company_id WHERE g.access_hash=? AND g.access_expires>? AND c.active=TRUE AND u.active=TRUE AND u.role IN ('master','owner') AND (u.expires_at IS NULL OR u.expires_at>?)",OAuthRules.hash(authorization.substring(7)),now(),now());
        if(rows.size()!=1)throw CrmException.unauthorized();
        var row=rows.getFirst();String scope=(String)row.get("scopes"),company=(String)row.get("company_id");
        if(!"master".equals(row.get("role"))&&OAuthRules.includes(scope,McpSearchTools.SCOPE))throw CrmException.forbidden();
        if("session".equals(op))return Map.of("scopes",List.of(scope.split(" ")));
        if("status".equals(op)&&OAuthRules.includes(scope,"status:read"))return Map.of("conectado",true,"acesso_mcp_externo",scope.contains(":write")?"operacoes_autorizadas":"somente_leitura");
        if("contexto_empresa".equals(op)&&OAuthRules.includes(scope,"profile:read"))return Map.of("perfil_publico",profiles.publicContext(company));
        if(op==null||arguments==null)throw CrmException.invalid("Operação inválida.");
        if(McpSearchTools.handles(op)&&OAuthRules.includes(scope,McpSearchTools.SCOPE))return search.execute(new Account((String)row.get("user_id"),company,"",(String)row.get("role")),op,arguments);
        String required=McpBusinessTools.scopeFor(op);
        if(required!=null&&OAuthRules.includes(scope,required))return business.execute(company,op,arguments);
        required=McpWhatsAppTools.scopeFor(op);
        if(required!=null&&OAuthRules.includes(scope,required))return whatsapp.execute(company,op,arguments,num(row.get("authorized_at")));
        throw CrmException.forbidden();
    }
}
