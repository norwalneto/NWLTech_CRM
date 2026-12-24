package nwltech.crm.backendjava;

import nwltech.crm.backendjava.modules.whatsapp.domain.MetaWebhookContract;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MetaWebhookContractTests {
    @Test void tokenMatchesPythonLegacyFernetDerivation(){
        String synthetic=Base64.getUrlEncoder().encodeToString(new byte[32]);
        assertEquals("7fd019417170ffc75ad1cd00fe900db13dd6413a5fa5ae1e582cea3d883420ef", MetaWebhookContract.verificationToken("",synthetic));
        assertEquals("token-explicito-de-teste",MetaWebhookContract.verificationToken("token-explicito-de-teste",synthetic));
        assertEquals("",MetaWebhookContract.verificationToken("","invalido"));
    }
    @Test void publicCallbackPreservesLegacyPathAndRejectsMisdirection(){
        String expected="https://crm.example.invalid/api/webhooks/whatsapp/empresas";
        assertEquals(expected,MetaWebhookContract.callback("","https://crm.example.invalid/"));
        assertEquals(expected,MetaWebhookContract.callback(expected,"https://other.example.invalid"));
        assertEquals("",MetaWebhookContract.callback("","http://crm.example.invalid"));
        assertEquals("",MetaWebhookContract.callback("","https://crm.example.invalid/wrong"));
        assertEquals("",MetaWebhookContract.callback("https://crm.example.invalid/wrong","https://crm.example.invalid"));
    }
}
