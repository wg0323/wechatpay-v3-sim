package com.wechatpaysim.notify.security;

import com.wechatpaysim.config.SimProperties;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class NotifyUrlGuardTest {

    private SimProperties properties() {
        SimProperties properties = new SimProperties();
        properties.getNotify().setAllowedCidrs(List.of("10.0.0.0/8"));
        properties.getNotify().setAllowHosts(List.of("localhost"));
        properties.getNotify().setAllowedPorts(List.of(8080));
        return properties;
    }

    @Test
    void should_allow_private_cidr_and_explicit_host_when_configured() throws Exception {
        NotifyUrlGuard guard = new NotifyUrlGuard(properties());
        assertFalse(guard.validate("http://10.1.2.3:8080/notify").isEmpty());
        assertFalse(guard.validate("http://localhost:8080/notify").isEmpty());
    }

    @Test
    void should_reject_when_address_public_or_port_not_allowed_or_userinfo_present() {
        NotifyUrlGuard guard = new NotifyUrlGuard(properties());
        assertThrows(NotifyUrlRejectedException.class, () -> guard.validate("http://127.0.0.1:8080/notify"));
        assertThrows(NotifyUrlRejectedException.class, () -> guard.validate("http://8.8.8.8:8080/notify"));
        assertThrows(NotifyUrlRejectedException.class, () -> guard.validate("http://10.1.2.3:9090/notify"));
        assertThrows(NotifyUrlRejectedException.class,
                () -> guard.validate("http://user:pass@10.1.2.3:8080/notify"));
        assertThrows(NotifyUrlRejectedException.class, () -> guard.validate("ftp://10.1.2.3:8080/notify"));
        assertThrows(NotifyUrlRejectedException.class, () -> guard.validate("http://169.254.169.254:8080/latest"));
    }
}
