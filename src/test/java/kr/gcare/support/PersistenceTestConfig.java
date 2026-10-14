package kr.gcare.support;

import java.util.UUID;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.security.SecureRandom;
import javax.persistence.EntityManagerFactory;
import javax.sql.DataSource;
import kr.gcare.config.PersistenceConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.annotation.PersistenceExceptionTranslationPostProcessor;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import kr.gcare.security.SensitiveFieldCipher;
import org.springframework.transaction.annotation.EnableTransactionManagement;

@Configuration
@EnableTransactionManagement
@ComponentScan({"kr.gcare.persistence", "kr.gcare.service"})
public class PersistenceTestConfig {
    @Bean public kr.gcare.security.ClamavScanner clamavScanner(Environment environment) { return new kr.gcare.security.ClamavScanner(environment); }
    @Bean public SensitiveFieldCipher sensitiveFieldCipher(Environment environment) {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        Map<String, Object> properties = new HashMap<>();
        properties.put("gcare.crypto.active-key-id", "testkey");
        properties.put("gcare.crypto.key.testkey", Base64.getEncoder().encodeToString(key));
        ((ConfigurableEnvironment) environment).getPropertySources()
            .addFirst(new MapPropertySource("synthetic-crypto", properties));
        return new SensitiveFieldCipher(environment);
    }

    @Bean public DataSource dataSource() {
        return new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "");
    }

    @Bean public LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource dataSource) {
        LocalContainerEntityManagerFactoryBean factory = new PersistenceConfig()
            .entityManagerFactory(dataSource, new MockEnvironment());
        // Schema creation is confined to an isolated in-memory test database.
        factory.getJpaPropertyMap().put("hibernate.hbm2ddl.auto", "create-drop");
        return factory;
    }

    @Bean public JpaTransactionManager transactionManager(EntityManagerFactory factory) {
        return new JpaTransactionManager(factory);
    }

    @Bean public static PersistenceExceptionTranslationPostProcessor exceptionTranslation() {
        return new PersistenceExceptionTranslationPostProcessor();
    }
}
