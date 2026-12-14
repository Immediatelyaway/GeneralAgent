package io.generalagent;

import io.generalagent.common.ApiException;
import io.generalagent.common.Auth;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class HostSecurityTest {
    @Test void rejectUnmappedAccountsInsteadOfAliasingTheDemoUser() {
        assertThat(Auth.userId(() -> "123")).isEqualTo(123);
        assertThatThrownBy(() -> Auth.userId(null)).isInstanceOf(ApiException.class);
        for (String name : new String[]{"user","0","-1","01","+1","9999999999999999999999"}) {
            assertThatThrownBy(() -> Auth.userId(() -> name)).isInstanceOf(ApiException.class);
        }
    }
}
