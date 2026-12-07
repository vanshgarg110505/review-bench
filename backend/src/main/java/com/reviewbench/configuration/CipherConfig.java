package com.reviewbench.configuration;

import com.reviewbench.common.security.SecretCipher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class CipherConfig {

    @Bean
    SecretCipher secretCipher(ReviewBenchProperties props) {
        return new SecretCipher(props.secretKey(), props.secretKeyPrevious());
    }
}
