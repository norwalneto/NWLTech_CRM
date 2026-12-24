package nwltech.crm.backendjava;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@org.springframework.test.context.ActiveProfiles("dev")
@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:crm_context_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE","crm.master.email=","crm.master.password="})
class BackendJavaApplicationTests {

    @Test
    void contextLoads() {
    }

}



