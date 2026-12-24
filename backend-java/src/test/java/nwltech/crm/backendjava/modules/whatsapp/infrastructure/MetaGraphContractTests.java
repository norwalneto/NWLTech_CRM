package nwltech.crm.backendjava.modules.whatsapp.infrastructure;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import nwltech.crm.backendjava.shared.web.CrmException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.*;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

@ExtendWith(OutputCaptureExtension.class)
class MetaGraphContractTests {
    private RestClient.Builder builder=RestClient.builder();
    private final MockRestServiceServer server=MockRestServiceServer.bindTo(builder).build();
    private final MetaGraph graph=new MetaGraph(true,"v27.0",new ObjectMapper(),builder.build());
    private static Map<String,String> decoded(URI uri){
        var result=new HashMap<String,String>();
        for(String pair:uri.getRawQuery().split("&")){
            String[] parts=pair.split("=",2);
            result.put(parts[0],URLDecoder.decode(parts[1],StandardCharsets.UTF_8));
        }return result;
    }
    @Test void opaqueOAuthParametersAreStrictlyEncoded(){
        String code="fixture+A/B=%25&x?{z}";
        String secret="fixture-only-secret";
        Map<String,String> query=Map.of("client_id","123456","client_secret",secret,"code",code);
        server.expect(request->{
            assertEquals("/v27.0/oauth/access_token",request.getURI().getPath());
            assertTrue(request.getURI().getRawQuery().contains("%2B"));
            assertTrue(request.getURI().getRawQuery().contains("%2525"));
            assertTrue(request.getURI().getRawQuery().contains("%26"));
            assertEquals(query,decoded(request.getURI()));
        }).andExpect(method(HttpMethod.GET)).andRespond(withSuccess("{\"access_token\":\"fixture-token\"}",MediaType.APPLICATION_JSON));
        assertEquals("fixture-token",graph.get("oauth/access_token","",query).get("access_token"));
        server.verify();
    }
    @Test void tokenInspectionAndSubscribeKeepLegacyContract(){
        String token="fixture|token+other";
        server.expect(request->{
            assertEquals("/v27.0/debug_token",request.getURI().getPath());
            assertEquals(Map.of("input_token",token),decoded(request.getURI()));
        }).andExpect(method(HttpMethod.GET)).andExpect(header(HttpHeaders.AUTHORIZATION,"Bearer 123456|fixture-app"))
            .andRespond(withSuccess("{\"data\":{\"is_valid\":true}}",MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://graph.facebook.com/v27.0/123456/subscribed_apps"))
            .andExpect(method(HttpMethod.POST)).andExpect(header(HttpHeaders.AUTHORIZATION,"Bearer "+token))
            .andExpect(content().contentType(MediaType.APPLICATION_JSON))
            .andExpect(content().json("{\"override_callback_uri\":\"https://example.invalid/api/webhooks/whatsapp/empresas\",\"verify_token\":\"fixture-verify\"}"))
            .andRespond(withSuccess("{\"success\":true}",MediaType.APPLICATION_JSON));
        graph.get("debug_token","123456|fixture-app",Map.of("input_token",token));
        assertEquals(true,graph.post("123456/subscribed_apps",token,Map.of(
            "override_callback_uri","https://example.invalid/api/webhooks/whatsapp/empresas","verify_token","fixture-verify")).get("success"));
        server.verify();
    }
    @Test void graphRejectionExposesOnlySafeDiagnosticFields(CapturedOutput output){
        String privateMarker="DO_NOT_LOG_FIXTURE_BODY_TOKEN_ID_OR_URL";
        server.expect(request->assertEquals("/v27.0/oauth/access_token",request.getURI().getPath()))
            .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON).body(
                "{\"error\":{\"type\":\"OAuthException\",\"code\":190,\"error_subcode\":467,\"message\":\""+privateMarker+"\",\"fbtrace_id\":\""+privateMarker+"\"}}"));
        CrmException ex=assertThrows(CrmException.class,()->graph.get("oauth/access_token","",
            Map.of("client_id","123456","client_secret",privateMarker,"code",privateMarker)));
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY,ex.status());
        assertTrue(ex.getMessage().contains("troca do código de autorização"));
        assertTrue(ex.getMessage().contains("Inicie uma nova conexão"));
        assertFalse(ex.getMessage().contains(privateMarker));
        String events=output.getAll();
        assertTrue(events.contains("operacao=OAUTH_EXCHANGE http=400 codigo=190 subcodigo=467 tipo=OAuthException"),events);
        assertFalse(events.contains(privateMarker),events);
        server.verify();
    }
    @Test void tokenInspectionParsesValidMetaJsonRegardlessOfMediaType(CapturedOutput output){
        server.expect(request->assertEquals("/v27.0/debug_token",request.getURI().getPath()))
            .andExpect(header(HttpHeaders.AUTHORIZATION,"Bearer 123456|fixture-app"))
            .andRespond(withSuccess("{\"data\":{\"is_valid\":true,\"app_id\":\"123456\"}}",
                MediaType.parseMediaType("text/javascript;charset=UTF-8")));
        var data=(Map<?,?>)graph.get("debug_token","123456|fixture-app",Map.of("input_token","fixture-token")).get("data");
        assertEquals(true,data.get("is_valid"));
        assertTrue(output.getAll().contains("operacao=TOKEN_INSPECTION http=200 conteudo=JAVASCRIPT"));
        server.verify();
    }
    @Test void tokenInspectionDiagnosticDistinguishesInvalidJsonFromTransport(CapturedOutput output){
        String marker="fixture-private-response";
        server.expect(request->assertEquals("/v27.0/debug_token",request.getURI().getPath()))
            .andRespond(withSuccess("<html>"+marker+"</html>",MediaType.TEXT_HTML));
        CrmException ex=assertThrows(CrmException.class,()->graph.get("debug_token","fixture-private-app",Map.of("input_token",marker)));
        assertEquals(HttpStatus.BAD_GATEWAY,ex.status());
        String events=output.getAll();
        assertTrue(events.contains("operacao=TOKEN_INSPECTION http=200 conteudo=HTML motivo=JSON_INVALIDO"),events);
        assertFalse(events.contains(marker),events);
        assertFalse(events.contains("fixture-private-app"),events);
        server.verify();
    }
    @Test void tokenInspectionTransportTimeoutHasSafeExceptionCategory(CapturedOutput output){
        String marker="fixture-private-exception";
        server.expect(request->assertEquals("/v27.0/debug_token",request.getURI().getPath()))
            .andRespond(withException(new java.net.SocketTimeoutException(marker)));
        CrmException ex=assertThrows(CrmException.class,()->graph.get("debug_token","fixture-private-app",Map.of("input_token",marker)));
        assertEquals(HttpStatus.BAD_GATEWAY,ex.status());
        String events=output.getAll();
        assertTrue(events.contains("operacao=TOKEN_INSPECTION excecao=RESOURCE_ACCESS causa=TIMEOUT"),events);
        assertFalse(events.contains(marker),events);
        assertFalse(events.contains("fixture-private-app"),events);
        server.verify();
    }
    @Test void subscriptionRejectionDoesNotRevealPathOrUntrustedType(CapturedOutput output){
        String untrusted="fixture-unsafe-type";
        server.expect(requestTo("https://graph.facebook.com/v27.0/998877/subscribed_apps"))
            .andRespond(withStatus(HttpStatus.FORBIDDEN).contentType(MediaType.APPLICATION_JSON).body(
                "{\"error\":{\"type\":\""+untrusted+"\",\"code\":200,\"error_subcode\":1,\"message\":\"fixture-private-message\"}}"));
        CrmException ex=assertThrows(CrmException.class,()->graph.post("998877/subscribed_apps","fixture-sensitive-token",Map.of()));
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY,ex.status());
        assertTrue(ex.getMessage().contains("inscrição do webhook"));
        String events=output.getAll();
        assertTrue(events.contains("operacao=SUBSCRIBE_APP http=403 codigo=200 subcodigo=1 tipo=indisponivel"),events);
        assertFalse(events.contains(untrusted),events);
        assertFalse(events.contains("998877"),events);
        assertFalse(events.contains("fixture-sensitive-token"),events);
        server.verify();
    }
}
