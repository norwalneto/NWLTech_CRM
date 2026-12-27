package nwltech.crm.backendjava.modules.dot;

import java.util.Optional;
import nwltech.crm.backendjava.modules.dot.application.DotAccess;
import nwltech.crm.backendjava.modules.identity.domain.*;
import nwltech.crm.backendjava.shared.web.CrmException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DotAccessTests {
    private final String token="a".repeat(43);
    @Test void disabledAndWrongSecretAlwaysFailClosed() {
        IdentityRepository users=mock(IdentityRepository.class);
        assertThrows(CrmException.class,()->new DotAccess(users,false,token,"owner@example.invalid",false).company(token));
        assertThrows(CrmException.class,()->new DotAccess(users,true,token,"owner@example.invalid",false).company("b".repeat(43)));
        verifyNoInteractions(users);
    }
    @Test void nonMasterCannotAccessAndWritesDefaultDisabled(){
        IdentityRepository users=mock(IdentityRepository.class);
        when(users.findByEmail("owner@example.invalid")).thenReturn(Optional.of(new UserCredentials(new Account("u","c","owner@example.invalid","owner"),"synthetic",true,null)));
        DotAccess access=new DotAccess(users,true,token,"owner@example.invalid",false);
        assertThrows(CrmException.class,()->access.company(token));
        assertThrows(CrmException.class,access::requireSend);
    }
    @Test void validTokenResolvesOnlyConfiguredActiveMaster(){
        IdentityRepository users=mock(IdentityRepository.class);
        when(users.findByEmail("owner@example.invalid")).thenReturn(Optional.of(new UserCredentials(new Account("u","own-company","owner@example.invalid","master"),"synthetic",true,null)));
        DotAccess access=new DotAccess(users,true,token,"owner@example.invalid",true);
        assertEquals("own-company",access.company(token));assertFalse(access.canSend());
        access.toggle(true);assertTrue(access.canSend());assertTrue(access.startAfter()>0);
        access.toggle(false);assertFalse(access.canSend());
    }
}
