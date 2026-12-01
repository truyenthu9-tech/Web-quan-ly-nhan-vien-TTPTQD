package vn.ptqd.auth;

import static org.assertj.core.api.Assertions.*;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;

class TokensTest {
    private String key(){
        byte[] bytes=new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    @Test void tiesJwtToOneAccountAndSession(){
        var implementation=new Tokens(key(),900);
        var account=UUID.randomUUID();
        var session=UUID.randomUUID();
        var token=implementation.issue(account,session,"EMPLOYEE",10,Instant.now().plusSeconds(20));
        var jwt=implementation.decode(token.getTokenValue());
        assertThat(jwt.getSubject()).isEqualTo(account.toString());
        assertThat(jwt.getClaimAsString("sid")).isEqualTo(session.toString());
        assertThat(jwt.getAudience()).containsExactly("ptqd-api");
    }

    @Test void rejectsExpiredOrUntrustedTokens(){
        var implementation=new Tokens(key(),900);
        var account=UUID.randomUUID();
        var session=UUID.randomUUID();
        var other=new Tokens(key(),900).issue(account,session,"EMPLOYEE",1,Instant.now().plusSeconds(10));
        assertThatThrownBy(()->implementation.issue(account,session,"EMPLOYEE",1,Instant.now().minusSeconds(10)))
            .isInstanceOf(Fault.class);
        assertThatThrownBy(()->implementation.decode(other.getTokenValue())).isInstanceOf(Fault.class);
    }
}
