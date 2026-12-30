package com.competitionpartner.modules.auth.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.auth.dto.RegisterRequest;
import com.competitionpartner.modules.user.domain.AccountRow;
import com.competitionpartner.modules.user.mapper.AccountMapper;
import com.competitionpartner.modules.user.service.AccountService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProductionAccountPolicyTest {
    @Test void registrationClosedOutsideLocalMode() {
        var mapper=mock(AccountMapper.class);
        var service=new AccountService(mapper,mock(PasswordEncoder.class),false);
        var error=assertThrows(ApiException.class,()->service.register(new RegisterRequest("test@example.invalid","test-passphrase","测试","ADULT")));
        assertEquals("REGISTRATION_CLOSED",error.code()); verifyNoInteractions(mapper);
    }
    @Test void unverifiedAccountCannotAuthenticateOutsideLocalMode() {
        var mapper=mock(AccountMapper.class); var row=new AccountRow();
        row.setId(1L); row.setStatus("ACTIVE"); row.setPasswordHash("unused-test-hash");
        when(mapper.findByEmail("test@example.invalid")).thenReturn(row); when(mapper.roles(1L)).thenReturn(List.of("USER"));
        var details=new AccountUserDetailsService(mapper,false).loadUserByUsername("test@example.invalid");
        assertFalse(details.isEnabled());
    }
}
