package com.flipkart.grayskull.configuration;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.web.firewall.HttpFirewall;
import org.springframework.security.web.firewall.StrictHttpFirewall;

@Configuration
public class HttpFirewallConfiguration {

    /**
     * Secret names can contain "/" (for example "authn-Prod-http://10.47.1.68:80-cl26"). Clients send such names
     * URL-encoded in the path ("%2F"), so the encoded slash and encoded double slash have to be allowed.
     * A raw "//" in the request URI is still rejected. All other default checks stay on.
     */
    @Bean
    public HttpFirewall httpFirewall() {
        StrictHttpFirewall firewall = new StrictHttpFirewall();
        firewall.setAllowUrlEncodedSlash(true);
        firewall.setAllowUrlEncodedDoubleSlash(true);
        // Tomcat passes "%2F" through undecoded (see WebServerConfiguration), so the decoded path still holds "%".
        firewall.setAllowUrlEncodedPercent(true);
        // setAllowUrlEncodedDoubleSlash also unblocks a raw "//". Block it again on the raw request URI.
        firewall.getEncodedUrlBlocklist().add("//");
        return firewall;
    }
}
