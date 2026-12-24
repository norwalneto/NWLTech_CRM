package nwltech.crm.backendjava.modules.whatsapp.infrastructure;

import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.*;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.ObjectMapper;
import nwltech.crm.backendjava.modules.whatsapp.domain.MetaGateway;
import nwltech.crm.backendjava.shared.web.CrmException;

@Component
@Profile({"dev","prod"})
public class MetaGraph implements MetaGateway {
    private static final Logger log=LoggerFactory.getLogger(MetaGraph.class);
    private static final String HOST="https://graph.facebook.com";
    private static final Set<String> SAFE_ERROR_TYPES=Set.of(
        "OAuthException","GraphMethodException","GraphAPIException","FacebookApiException");
    private final RestClient http;
    private final ObjectMapper mapper;
    private final String version;
    private final boolean enabled;

    @Autowired
    public MetaGraph(@Value("${crm.whatsapp.enabled:false}")boolean enabled,
                     @Value("${crm.whatsapp.version:}")String version,ObjectMapper mapper) {
        this(enabled,version,mapper,productionClient());
    }
    MetaGraph(boolean enabled,String version,ObjectMapper mapper,RestClient http){
        this.enabled=enabled;
        this.version=version;
        this.mapper=mapper;
        this.http=http;
    }
    private static RestClient productionClient(){
        var factory=new JdkClientHttpRequestFactory(HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(7)).followRedirects(HttpClient.Redirect.NEVER).build());
        factory.setReadTimeout(Duration.ofSeconds(18));
        return RestClient.builder().baseUrl(HOST).requestFactory(factory).build();
    }

    public boolean enabled(){return enabled&&version.matches("v[0-9]{1,3}\\.[0-9]{1,2}");}
    public String version(){return version;}
    public void requireEnabled(){
        if(!enabled())throw new CrmException(HttpStatus.CONFLICT,"Integração Meta desabilitada no ambiente local.");
    }
    public Map<String,Object> get(String path,String token,Map<String,?> query){
        return call(HttpMethod.GET,path,token,query,null);
    }
    public Map<String,Object> post(String path,String token,Map<String,?> data){
        return call(HttpMethod.POST,path,token,Map.of(),data);
    }

    private enum Operation {
        OAUTH_EXCHANGE("troca do código de autorização"),
        TOKEN_INSPECTION("validação da autorização"),
        PHONE_LIST("consulta de números autorizados"),
        PHONE_INFO("consulta do número"),
        SUBSCRIBE_APP("inscrição do webhook"),
        TEMPLATE_LIST("consulta de modelos"),
        TEMPLATE_CREATE("cadastro do modelo"),
        SEND_MESSAGE("envio da mensagem"),
        OTHER("consulta à Meta");

        final String label;
        Operation(String label){this.label=label;}
        static Operation identify(HttpMethod method,String path){
            if("oauth/access_token".equals(path))return OAUTH_EXCHANGE;
            if("debug_token".equals(path))return TOKEN_INSPECTION;
            if(path.matches("[0-9]+/phone_numbers"))return PHONE_LIST;
            if(path.matches("[0-9]+/subscribed_apps"))return SUBSCRIBE_APP;
            if(path.matches("[0-9]+/message_templates"))return HttpMethod.GET.equals(method)?TEMPLATE_LIST:TEMPLATE_CREATE;
            if(path.matches("[0-9]+/messages"))return SEND_MESSAGE;
            if(path.matches("[0-9]+"))return PHONE_INFO;
            return OTHER;
        }
    }

    /*
     * Treat opaque codes/tokens/cursors as URI variables, not expanded template
     * fragments. A literal '+' must travel as %2B; never let the receiver
     * interpret it as a form-space or accidentally double-decode a percent.
     */
    static URI encodedUri(String version,String path,Map<String,?> query){
        var builder=UriComponentsBuilder.fromUriString(HOST).pathSegment(version).pathSegment(path.split("/"));
        Map<String,Object> values=new LinkedHashMap<>();
        int index=0;
        for(var entry:query.entrySet()){
            if(!entry.getKey().matches("[A-Za-z0-9_]+")||entry.getValue()==null)
                throw CrmException.invalid("Parâmetro Meta inválido.");
            String variable="queryValue"+index++;
            builder.queryParam(entry.getKey(),"{"+variable+"}");
            values.put(variable,entry.getValue());
        }
        return builder.encode(StandardCharsets.UTF_8).buildAndExpand(values).toUri();
    }
    private record MetaError(Integer code,Integer subcode,String type){}
    private static Integer numeric(Object value){
        if(!(value instanceof Number number))return null;
        long n=number.longValue();
        return n>=0&&n<=Integer.MAX_VALUE?(int)n:null;
    }
    private static MetaError safeError(Object value){
        if(!(value instanceof Map<?,?> error))return new MetaError(null,null,"indisponivel");
        String type=error.get("type") instanceof String t&&SAFE_ERROR_TYPES.contains(t)?t:"indisponivel";
        return new MetaError(numeric(error.get("code")),numeric(error.get("error_subcode")),type);
    }
    private MetaError responseError(RestClientResponseException ex){
        byte[] body=ex.getResponseBodyAsByteArray();
        if(body==null||body.length==0||body.length>65536)return safeError(null);
        try{
            Map<?,?> decoded=mapper.readValue(body,Map.class);
            return safeError(decoded==null?null:decoded.get("error"));
        }catch(Exception ignored){return safeError(null);}
    }
    private CrmException rejected(Operation operation,int status,MetaError error){
        // No exception, URL, header, identifier, raw body, provider message or token is logged.
        log.warn("Meta Graph recusou: operacao={} http={} codigo={} subcodigo={} tipo={}",
            operation.name(),status,error.code(),error.subcode(),error.type());
        Integer code=error.code();
        String stage="Falha na "+operation.label+". ";
        if(Objects.equals(code,190))
            return new CrmException(HttpStatus.UNPROCESSABLE_ENTITY,stage+"A autorização expirou ou foi recusada. Inicie uma nova conexão.");
        if(Objects.equals(code,191))
            return new CrmException(HttpStatus.UNPROCESSABLE_ENTITY,stage+"Confira os endereços autorizados do aplicativo Meta.");
        if(Objects.equals(code,10)||Objects.equals(code,200)||Objects.equals(code,294))
            return new CrmException(HttpStatus.UNPROCESSABLE_ENTITY,stage+"Confira as permissões do aplicativo e seu acesso ao WhatsApp Business.");
        if(Objects.equals(code,100))
            return new CrmException(HttpStatus.UNPROCESSABLE_ENTITY,stage+"A Meta recusou os parâmetros. Inicie uma nova autorização; se persistir, confira a configuração do aplicativo.");
        if(status==429||Objects.equals(code,4)||Objects.equals(code,17)||Objects.equals(code,32)||Objects.equals(code,613))
            return new CrmException(HttpStatus.SERVICE_UNAVAILABLE,stage+"A Meta limitou temporariamente as operações. Aguarde antes de tentar novamente.");
        if(status>=400&&status<500||status>=200&&status<300&&code!=null)
            return new CrmException(HttpStatus.UNPROCESSABLE_ENTITY,stage+"A Meta recusou a solicitação. Confira as permissões e a configuração.");
        return new CrmException(HttpStatus.BAD_GATEWAY,stage+"A Meta não confirmou a operação. Tente novamente em uma nova conexão.");
    }

    private Map<String,Object> call(HttpMethod method,String path,String token,Map<String,?> query,Map<String,?> payload){
        requireEnabled();
        if(!path.matches("[A-Za-z0-9_/]+")||path.contains("//"))throw CrmException.invalid("Recurso inválido.");
        Operation operation=Operation.identify(method,path);
        try{
            var request=http.method(method).uri(encodedUri(version,path,query));
            if(token!=null&&!token.isBlank())request.header(HttpHeaders.AUTHORIZATION,"Bearer "+token);
            if(payload!=null)request.contentType(MediaType.APPLICATION_JSON).body(payload);
            var response=request.retrieve().toEntity(new ParameterizedTypeReference<Map<String,Object>>(){});
            var result=response.getBody();
            int status=response.getStatusCode().value();
            if(!response.getStatusCode().is2xxSuccessful()||result==null||result.get("error")!=null)
                throw rejected(operation,status,safeError(result==null?null:result.get("error")));
            log.debug("Meta Graph confirmou: operacao={} http={}",operation.name(),status);
            return result;
        }catch(RestClientResponseException e){
            throw rejected(operation,e.getStatusCode().value(),responseError(e));
        }catch(RestClientException e){
            // Do not log the exception: RestClient errors may contain secrets in their URI/body.
            log.warn("Meta Graph indisponivel: operacao={} motivo=transporte_ou_resposta_invalida",operation.name());
            throw new CrmException(HttpStatus.BAD_GATEWAY,"Falha na "+operation.label+". A Meta não respondeu ou retornou uma resposta inválida.");
        }
    }
}
