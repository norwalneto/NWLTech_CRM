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
        assertThrows(CrmException.class,()->new DotAccess(users,false,token,"owner@example.invalid",false,"",0,0,100).company(token));
        assertThrows(CrmException.class,()->new DotAccess(users,true,token,"owner@example.invalid",false,"",0,0,100).company("b".repeat(43)));
        verifyNoInteractions(users);
    }
    @Test void nonMasterCannotAccessAndWritesDefaultDisabled(){
        IdentityRepository users=mock(IdentityRepository.class);
        when(users.findByEmail("owner@example.invalid")).thenReturn(Optional.of(new UserCredentials(new Account("u","c","owner@example.invalid","owner"),"synthetic",true,null)));
        DotAccess access=new DotAccess(users,true,token,"owner@example.invalid",false,"",0,0,100);
        assertThrows(CrmException.class,()->access.company(token));
        assertThrows(CrmException.class,access::requireSend);
    }
    @Test void testModeAuthorizesExactlyOneInboundOnly(){
        IdentityRepository users=mock(IdentityRepository.class);
        DotAccess access=new DotAccess(users,true,token,"owner@example.invalid",true,"test-id",9,100,100);
        assertTrue(access.testMode());assertTrue(access.eligibleMessage("test-id",9,101));
        assertFalse(access.eligibleMessage("other-id",9,101));assertFalse(access.eligibleMessage("test-id",10,101));assertFalse(access.eligibleMessage("test-id",9,99));
    }
    @Test void controlledFollowupsMayUseLatestMessageFromSameTestConversationOnly(){
        IdentityRepository users=mock(IdentityRepository.class);
        DotAccess access=new DotAccess(users,true,token,"owner@example.invalid",true,"test-id",0,100,100);
        assertTrue(access.eligibleMessage("test-id",10,101));assertTrue(access.eligibleMessage("test-id",11,102));
        assertFalse(access.eligibleMessage("other-id",11,102));assertFalse(access.eligibleMessage("test-id",1,99));
        assertFalse(new DotAccess(users,true,token,"owner@example.invalid",true,"",0,100,100).eligibleMessage("",11,102));
    }
    @Test void durableCutoffSurvivesOffOnAndRestartWithoutReopeningOlderHistory(){
        IdentityRepository users=mock(IdentityRepository.class);
        DotAccess access=new DotAccess(users,true,token,"owner@example.invalid",true,"",0,0,100);
        assertEquals(100,access.startAfter());assertFalse(access.active());
        access.toggle(true);access.toggle(false);access.toggle(true);
        assertEquals(100,access.startAfter());assertTrue(access.eligibleMessage("contact",1,101));
        assertFalse(access.eligibleMessage("contact",1,99));
        DotAccess restarted=new DotAccess(users,true,token,"owner@example.invalid",true,"",0,0,100);
        assertEquals(100,restarted.startAfter());assertFalse(restarted.active());assertFalse(restarted.canSend());
        restarted.toggle(true);assertTrue(restarted.canSend());assertTrue(restarted.eligibleMessage("contact",1,101));
        DotAccess missingCutoff=new DotAccess(users,true,token,"owner@example.invalid",true,"",0,0,0);
        missingCutoff.toggle(true);assertFalse(missingCutoff.canSend());assertFalse(missingCutoff.eligibleMessage("contact",1,101));
    }
    @Test void validTokenResolvesOnlyConfiguredActiveMaster(){
        IdentityRepository users=mock(IdentityRepository.class);
        when(users.findByEmail("owner@example.invalid")).thenReturn(Optional.of(new UserCredentials(new Account("u","own-company","owner@example.invalid","master"),"synthetic",true,null)));
        DotAccess access=new DotAccess(users,true,token,"owner@example.invalid",true,"",0,0,100);
        assertEquals("own-company",access.company(token));assertFalse(access.canSend());
        access.toggle(true);assertTrue(access.canSend());assertTrue(access.startAfter()>0);
        access.toggle(false);assertFalse(access.canSend());
    }
}
