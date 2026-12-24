package nwltech.crm.backendjava;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import static org.junit.jupiter.api.Assertions.*;

/** Actual local HTTP transport, emulating only the gateway-normalized forwarded headers. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "server.address=127.0.0.1","server.forward-headers-strategy=framework",
    "spring.datasource.url=jdbc:h2:mem:gateway_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "crm.master.email=master@example.invalid","crm.master.password=TEST_ONLY_NOT_A_REAL_PASSWORD",
    "crm.whatsapp.enabled=false","crm.whatsapp.webhook-enabled=false","crm.search.enabled=false","crm.ai.core-enabled=false","crm.mail.enabled=false",
    "crm.ai.auto-reply-enabled=false","crm.cookie.secure=true"
})
@ActiveProfiles("dev")
class PrivateGatewayOriginTests {
    private static final String ORIGIN="https://crm.example.invalid";
    private final HttpClient http=HttpClient.newHttpClient();
    @Value("${local.server.port}") int port;

    private HttpRequest.Builder request(String path){
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path))
            .header("X-Forwarded-Host","crm.example.invalid").header("X-Forwarded-Proto","https")
            .header("X-Forwarded-Port","443");
    }
    private HttpResponse<String> call(HttpRequest request) throws Exception {
        return http.send(request,HttpResponse.BodyHandlers.ofString());
    }
    private String cookie(HttpResponse<String> response,String name){
        return response.headers().allValues("Set-Cookie").stream()
            .map(value->value.split(";",2)[0]).filter(value->value.startsWith(name+"=")).findFirst().orElseThrow();
    }
    @Test void secureGatewayOriginAndReadiness() throws Exception {
        assertEquals(200,call(request("/readyz").GET().build()).statusCode());
        assertEquals(503,call(request("/api/webhooks/whatsapp/empresas").header("Content-Type","application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{}")).build()).statusCode());
        var options=call(request("/api/auth/opcoes").GET().build());
        assertEquals(200,options.statusCode());
        String csrf=cookie(options,"XSRF-TOKEN");
        var login=call(request("/api/auth/login").header("Origin",ORIGIN).header("Content-Type","application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"email\":\"master@example.invalid\",\"senha\":\"TEST_ONLY_NOT_A_REAL_PASSWORD\"}")).build());
        assertEquals(200,login.statusCode(),login.body());
        String session=cookie(login,"nwl_v2_session");
        assertTrue(login.headers().allValues("Set-Cookie").stream().anyMatch(s->s.startsWith("nwl_v2_session=")&&s.contains("Secure")&&s.contains("HttpOnly")));
        var valid=call(request("/api/leads").header("Origin",ORIGIN).header("Content-Type","application/json")
            .header("Cookie",session+"; "+csrf).header("X-XSRF-TOKEN",csrf.substring(csrf.indexOf('=')+1))
            .POST(HttpRequest.BodyPublishers.ofString("{\"nome\":\"Contato fictício\"}")).build());
        assertEquals(200,valid.statusCode(),valid.body());
        var invalid=call(request("/api/leads").header("Origin","https://forged.example.invalid")
            .header("Content-Type","application/json").header("Cookie",session+"; "+csrf)
            .header("X-XSRF-TOKEN",csrf.substring(csrf.indexOf('=')+1))
            .POST(HttpRequest.BodyPublishers.ofString("{\"nome\":\"Não deve gravar\"}")).build());
        assertEquals(403,invalid.statusCode());
        var list=call(request("/api/leads").header("Cookie",session).GET().build());
        assertEquals(200,list.statusCode());assertTrue(list.body().contains("\"total\":1"),list.body());
    }
}
