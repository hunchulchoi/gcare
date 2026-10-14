package kr.gcare.config;

import java.util.Properties;
import javax.persistence.EntityManagerFactory;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.dao.annotation.PersistenceExceptionTranslationPostProcessor;
import org.springframework.jdbc.datasource.lookup.JndiDataSourceLookup;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import kr.gcare.security.SensitiveFieldCipher;

@Configuration
@Profile("persistence")
@EnableTransactionManagement
@ComponentScan({"kr.gcare.persistence", "kr.gcare.service"})
public class PersistenceConfig {
    @Bean public kr.gcare.security.ClamavScanner clamavScanner(Environment environment) { return new kr.gcare.security.ClamavScanner(environment); }
    @Bean
    public SensitiveFieldCipher sensitiveFieldCipher(Environment environment) {
        return new SensitiveFieldCipher(environment);
    }

    @Bean
    public DataSource dataSource(Environment environment) {
        JndiDataSourceLookup lookup = new JndiDataSourceLookup();
        lookup.setResourceRef(true);
        return lookup.getDataSource(environment.getProperty(
            "gcare.datasource.jndi-name", "jdbc/gcare"));
    }

    @Bean
    public LocalContainerEntityManagerFactoryBean entityManagerFactory(
            DataSource dataSource, Environment environment) {
        HibernateJpaVendorAdapter adapter = new HibernateJpaVendorAdapter();
        adapter.setGenerateDdl(false);
        adapter.setShowSql(false);

        Properties properties = new Properties();
        properties.setProperty("hibernate.hbm2ddl.auto", "validate");
        properties.setProperty("hibernate.jdbc.time_zone", "UTC");
        String dialect = environment.getProperty("gcare.jpa.dialect");
        if (dialect != null && !dialect.trim().isEmpty()) {
            properties.setProperty("hibernate.dialect", dialect.trim());
        }

        LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(dataSource);
        factory.setPersistenceUnitName("gcare");
        factory.setPackagesToScan("kr.gcare.persistence");
        factory.setJpaVendorAdapter(adapter);
        factory.setJpaProperties(properties);
        return factory;
    }

    @Bean
    public JpaTransactionManager transactionManager(EntityManagerFactory entityManagerFactory) {
        return new JpaTransactionManager(entityManagerFactory);
    }

    @Bean
    public static PersistenceExceptionTranslationPostProcessor persistenceExceptionTranslation() {
        return new PersistenceExceptionTranslationPostProcessor();
    }
}
