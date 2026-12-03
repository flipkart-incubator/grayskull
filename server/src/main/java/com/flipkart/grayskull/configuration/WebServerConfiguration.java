package com.flipkart.grayskull.configuration;

import org.apache.tomcat.util.buf.EncodedSolidusHandling;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class WebServerConfiguration {

    /**
     * Tomcat rejects "%2F" in the path by default (400). Secret names can contain "/", and clients send them
     * URL-encoded, so keep "%2F" as is. Passing it through (instead of decoding) means it is never treated as a
     * path separator, and Spring MVC decodes it only inside the {secretName} path variable.
     */
    @Bean
    public WebServerFactoryCustomizer<TomcatServletWebServerFactory> encodedSlashCustomizer() {
        return factory -> factory.addConnectorCustomizers(connector ->
                connector.setEncodedSolidusHandling(EncodedSolidusHandling.PASS_THROUGH.getValue()));
    }
}
